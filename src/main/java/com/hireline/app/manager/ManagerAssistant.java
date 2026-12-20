package com.hireline.app.manager;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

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
import com.hireline.app.goal.RoundPlans;
import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.manager.ManagerCall;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.manager.ManagerTurn;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.ManagerRepository;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.RoundFeedbackRepository;

/**
 * The hiring manager's assistant: answers one chat message (prompt manager-chat v2). Each step the AI asks for tool
 * calls; code runs them ({@link ManagerTools}) and sends the results back as JSON data, until it replies or a code
 * limit is hit ({@value ManagerCall#MAX_STEPS} steps, {@value ManagerCall#MAX_PROPOSALS} proposals). It only proposes;
 * the manager confirms each decision ({@link DecideAsManager}). Not cached, like the pipeline agent: the right answer
 * depends on live data. Every call and result is saved in the turn's trace.
 */
@Service
public class ManagerAssistant {

    static final String PROMPT_NAME = "manager-chat";
    static final String PROMPT_VERSION = "v2";
    /** Earlier answers the AI sees, so "and the next one?" makes sense. */
    static final int EARLIER_TURNS = 3;

    private static final Logger log = LoggerFactory.getLogger(ManagerAssistant.class);

    private final ManagerRepository manager;
    private final CandidateRepository candidates;
    private final RoleProfileRepository profiles;
    private final ResumeFactRepository facts;
    private final InterviewRepository interviews;
    private final RoundFeedbackRepository feedback;
    private final PromptLibrary prompts;
    private final RoundPlans roundPlans;
    private final Finalists finalists;
    private final StructuredLlmCall llm;
    private final ObjectMapper json;

    public ManagerAssistant(ManagerRepository manager, CandidateRepository candidates, RoleProfileRepository profiles,
                            ResumeFactRepository facts, InterviewRepository interviews, RoundFeedbackRepository feedback,
                            PromptLibrary prompts, StructuredLlmCall llm, RoundPlans roundPlans, Finalists finalists,
                            ObjectMapper json) {
        this.roundPlans = roundPlans;
        this.finalists = finalists;
        this.manager = manager;
        this.candidates = candidates;
        this.profiles = profiles;
        this.facts = facts;
        this.interviews = interviews;
        this.feedback = feedback;
        this.prompts = prompts;
        this.llm = llm;
        this.json = json;
    }

    /** A turn a restart cut off would block the chat for ever (one answer at a time). */
    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedTurns() {
        int failed = manager.failInterrupted();
        if (failed > 0) {
            log.info("Marked {} interrupted hiring manager answer(s) as failed", failed);
        }
    }

    @Async
    public void answerInBackground(long turnId) {
        answer(turnId);
    }

    /** Always ends the turn, so the chat is never blocked. */
    void answer(long turnId) {
        ManagerTurn turn = manager.findTurn(turnId).orElseThrow();
        ManagerTools tools = new ManagerTools(turn.goalId(), turnId, turn.message(), candidates, profiles, facts,
                interviews, feedback, manager, roundPlans, finalists, json);
        ArrayNode trace = json.createArrayNode();
        Set<String> models = new LinkedHashSet<>();
        String promptVersion = PROMPT_VERSION;
        String failure = null;
        try {
            Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
            promptVersion = prompt.version();
            for (int step = 1; step <= ManagerCall.MAX_STEPS; step++) {
                var result = llm.callUncached(new LlmRequest(prompt.name(), prompt.version(), prompt.text(),
                        input(turn, step, tools, trace)).forGoal(turn.goalId()), new ManagerStepReader());
                models.add(result.model());
                tools.startStep(step);
                for (ManagerCall call : result.value().calls()) {
                    ObjectNode entry = trace.addObject().put("step", step).put("tool", call.tool()).put("model", result.model());
                    if (call.candidate() != null) {
                        entry.put("candidate", call.candidate());
                    }
                    if (call.decision() != null) {
                        entry.put("decision", call.decision());
                    }
                    entry.set("result", tools.run(call));
                }
                if (tools.reply() != null) { // every call of the step ran, a proposal after the reply included
                    boolean read = result.value().calls().stream().anyMatch(c -> c.tool().equals(ManagerCall.LIST)
                            || c.tool().equals(ManagerCall.EXPLAIN));
                    if (!read || step == ManagerCall.MAX_STEPS) {
                        break;
                    }
                    // A reply written before it saw what it read in the same step: not kept, it answers next step.
                    trace.addObject().put("step", step).put("note", "Reply dropped: written in the same step as a read, "
                            + "before its results. Reply in a step of its own.");
                    tools.dropReply();
                }
            }
        } catch (LlmCallFailedException e) {
            log.warn("Hiring manager answer {} failed: {}", turnId, e.getMessage());
            failure = "The assistant did not give a valid answer. Please ask again.";
        } catch (RuntimeException e) {
            log.error("Hiring manager answer {} failed", turnId, e);
            failure = "Something went wrong. Please ask again.";
        }
        String model = models.isEmpty() ? null : String.join(", ", models);
        if (failure != null) {
            finish(turn, ManagerTurn.Status.FAILED, null, failure, text(trace), promptVersion, model, tools.seen());
            return;
        }
        String answer = tools.reply() != null ? tools.reply()
                : "I stopped at my limit of " + ManagerCall.MAX_STEPS + " steps before writing an answer. Please ask in a "
                        + "simpler way.";
        // Written by code from what was saved, never the AI's claim.
        if (tools.proposals() > 0) {
            answer += "\n\n" + (tools.proposals() == 1 ? "1 proposal waits" : tools.proposals() + " proposals wait")
                    + " for your confirmation below.";
        } else if (tools.refusedProposals() > 0) {
            // The AI tried and code refused: say what really waits, an earlier proposal included.
            long waiting = manager.decisions(turn.goalId()).stream()
                    .filter(d -> d.status() == ManagerDecision.Status.PROPOSED).count();
            answer += "\n\n" + (waiting == 0 ? "No proposal was saved, so nothing waits for your confirmation."
                    : "No new proposal was saved; " + (waiting == 1 ? "1 earlier proposal waits" : waiting
                            + " earlier proposals wait") + " for your confirmation below.");
        }
        finish(turn, ManagerTurn.Status.DONE, answer, null, text(trace), promptVersion, model, tools.seen());
    }

    /**
     * Saves the turn; if that fails (a database error, text Postgres refuses), it still ends as FAILED, so the chat is
     * never blocked. Then a candidate who deleted their data while this answer ran is forgotten in it too.
     */
    private void finish(ManagerTurn turn, ManagerTurn.Status status, String answer, String error, String trace,
                        String promptVersion, String model, java.util.Collection<Long> seen) {
        try {
            manager.finishTurn(turn.id(), status, answer, error, trace, promptVersion, model, seen);
        } catch (RuntimeException e) {
            log.error("Saving hiring manager answer {} failed", turn.id(), e);
            manager.finishTurn(turn.id(), ManagerTurn.Status.FAILED, null, "Something went wrong. Please ask again.",
                    null, promptVersion, model, java.util.List.of());
            return;
        }
        for (long id : seen) {
            if (candidates.find(id).isEmpty()) {
                manager.forget(id, turn.goalId(), "");
            }
        }
    }

    /** JSON data: the manager's message (untrusted), a few earlier answers, and what happened so far in this answer. */
    private String input(ManagerTurn turn, int step, ManagerTools tools, ArrayNode trace) {
        ObjectNode input = json.createObjectNode().put("manager_message", turn.message()).put("step", step)
                .put("max_steps", ManagerCall.MAX_STEPS)
                .put("proposals_left", ManagerCall.MAX_PROPOSALS - tools.proposals());
        ArrayNode earlier = input.putArray("earlier_chat");
        List<ManagerTurn> done = manager.turns(turn.goalId()).stream()
                .filter(t -> t.id() < turn.id() && t.status() == ManagerTurn.Status.DONE).toList();
        done.subList(Math.max(0, done.size() - EARLIER_TURNS), done.size())
                .forEach(t -> earlier.addObject().put("manager", t.message()).put("assistant", t.answer()));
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
