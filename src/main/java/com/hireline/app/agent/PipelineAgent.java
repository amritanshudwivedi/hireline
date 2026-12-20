package com.hireline.app.agent;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.app.pipeline.BarRelaxation;
import com.hireline.app.pipeline.DropReport;
import com.hireline.app.pipeline.PipelineForecast;
import com.hireline.core.agent.AgentCall;
import com.hireline.core.agent.AgentRun;
import com.hireline.core.port.AgentRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;

/**
 * Phase 7: the pipeline agent. Each step the AI asks for tool calls (prompt pipeline-agent v1); code runs them
 * ({@link AgentTools}) and sends the results back as JSON data, until the AI finishes or a code limit is hit:
 * {@value AgentCall#MAX_STEPS} steps, {@value AgentCall#MAX_PROPOSALS} proposals. It only proposes; a recruiter
 * approves each action ({@link DecideAgentAction}). Every call and result is saved in the run's trace.
 */
@Service
public class PipelineAgent {

    static final String PROMPT_NAME = "pipeline-agent";
    static final String PROMPT_VERSION = "v2";

    private static final Logger log = LoggerFactory.getLogger(PipelineAgent.class);

    private final AgentRepository agent;
    private final PipelineForecast pipeline;
    private final BarRelaxation barRelaxation;
    private final DropReport drops;
    private final InterviewRepository interviews;
    private final CandidateRepository candidates;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final ObjectMapper json;

    public PipelineAgent(AgentRepository agent, PipelineForecast pipeline, BarRelaxation barRelaxation, DropReport drops,
                         InterviewRepository interviews, CandidateRepository candidates, PromptLibrary prompts,
                         StructuredLlmCall llm, ObjectMapper json) {
        this.drops = drops;
        this.agent = agent;
        this.pipeline = pipeline;
        this.barRelaxation = barRelaxation;
        this.interviews = interviews;
        this.candidates = candidates;
        this.prompts = prompts;
        this.llm = llm;
        this.json = json;
    }

    /** A run a restart cut off would stay RUNNING for ever and block the next one. */
    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedRuns() {
        int failed = agent.failInterrupted();
        if (failed > 0) {
            log.info("Marked {} interrupted agent run(s) as failed", failed);
        }
    }

    /** Slow AI work never runs in a web request (design rule 5). */
    @Async
    public void runInBackground(long runId) {
        run(runId);
    }

    /** Always ends the run: a run left RUNNING would block every later one on the goal until a restart. */
    void run(long runId) {
        boolean ended = false;
        try {
            runSteps(runId);
            ended = true;
        } finally {
            if (!ended) {
                try {
                    agent.finishRun(runId, AgentRun.Status.FAILED, 0, "Failed before it could finish; see the app log.",
                            null, "[]", null, null);
                } catch (RuntimeException e) {
                    log.error("Could not mark agent run {} as failed", runId, e);
                }
            }
        }
    }

    private void runSteps(long runId) {
        AgentRun started = agent.findRun(runId).orElseThrow();
        Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
        AgentTools tools = new AgentTools(runId, started.goalId(), pipeline, barRelaxation, drops, interviews, candidates,
                agent, json, Instant.now());
        ArrayNode trace = json.createArrayNode();
        // A run's steps may be answered by different providers (the fallback): each step's entries say which, and
        // the run keeps every model that answered, in order.
        java.util.Set<String> models = new java.util.LinkedHashSet<>();
        String promptVersion = prompt.version();
        int step = 0;
        String failure = null;
        try {
            steps:
            while (step < AgentCall.MAX_STEPS) {
                step++;
                // Not cached: the right answer depends on the goal's live data, which step 1's input does not hold.
                var result = llm.callUncached(new LlmRequest(prompt.name(), prompt.version(), prompt.text(),
                        input(step, tools, trace)).forGoal(started.goalId()), new AgentStepReader());
                models.add(result.model());
                promptVersion = result.promptVersion();
                for (AgentCall call : result.value().calls()) {
                    ObjectNode entry = trace.addObject().put("step", step).put("tool", call.tool())
                            .put("model", result.model());
                    if (call.option() != null) {
                        entry.put("option", call.option());
                    }
                    if (call.why() != null) {
                        entry.put("why", call.why());
                    }
                    entry.set("result", tools.run(call, step));
                    if (tools.finished()) {
                        break steps;
                    }
                }
                if (tools.proposals() >= AgentCall.MAX_PROPOSALS) {
                    break;
                }
            }
        } catch (LlmCallFailedException e) {
            log.warn("Agent run {} failed: {}", runId, e.getMessage());
            failure = "The AI did not give a valid answer: " + e.getMessage();
        } catch (RuntimeException e) {
            log.error("Agent run {} failed", runId, e);
            failure = "Failed: " + e.getMessage();
        }
        // Proposals saved before a failure stay: each was checked by code when it was made.
        String model = models.isEmpty() ? null : String.join(", ", models);
        if (failure != null) {
            agent.finishRun(runId, AgentRun.Status.FAILED, step, failure, null, text(trace), promptVersion, model);
        } else {
            agent.finishRun(runId, AgentRun.Status.DONE, step, stopReason(tools), tools.summary(), text(trace),
                    promptVersion, model);
        }
    }

    /** Code's line, shown beside the AI's summary: what was saved, never the AI's claim (review, 20 Dec). */
    private static String stopReason(AgentTools tools) {
        String end = tools.finished() ? "Finished."
                : tools.proposals() >= AgentCall.MAX_PROPOSALS
                        ? "Stopped at the limit of " + AgentCall.MAX_PROPOSALS + " proposals."
                        : "Stopped at the limit of " + AgentCall.MAX_STEPS + " steps.";
        String saved = switch (tools.proposals()) {
            case 0 -> " No proposals saved";
            case 1 -> " 1 proposal saved";
            default -> " " + tools.proposals() + " proposals saved";
        };
        String refused = tools.refusedProposals() == 0 ? "."
                : " (" + tools.refusedProposals() + " refused by code's checks).";
        return end + saved + refused;
    }

    /** The input is JSON data: what happened so far in this run, never instructions. */
    private String input(int step, AgentTools tools, ArrayNode trace) {
        ObjectNode input = json.createObjectNode()
                .put("step", step)
                .put("max_steps", AgentCall.MAX_STEPS)
                .put("proposals_left", AgentCall.MAX_PROPOSALS - tools.proposals());
        input.set("history", trace);
        return text(input);
    }

    private String text(Object node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
