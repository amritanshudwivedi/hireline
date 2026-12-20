package com.hireline.app.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.app.pipeline.BarRelaxation;
import com.hireline.app.pipeline.PipelineForecast;
import com.hireline.core.agent.AgentAction;
import com.hireline.core.agent.AgentRun;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.port.AgentRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

/**
 * Phase 7 on a real goal: the same set-up as DashboardFlowTest (one "lower the bar" option, R1), plus one
 * candidate whose AI interview invite expired unopened (E1). The fake AI's canned answer reads all three tools,
 * proposes E1 and R1, and finishes.
 */
@HireLineIntegrationTest
class AgentFlowTest {

    static final String OUTBOUND = "Outbound prospecting (cold calls, cold email)";

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired RoleProfileRepository profiles;
    @Autowired com.hireline.app.pipeline.DropReport drops;
    @Autowired CandidateRepository candidates;
    @Autowired ResumeFactRepository facts;
    @Autowired MoveStage moveStage;
    @Autowired InviteToInterview invite;
    @Autowired InterviewRepository interviews;
    @Autowired EmailOutbox outbox;
    @Autowired AgentRepository agent;
    @Autowired AskAgent askAgent;
    @Autowired DecideAgentAction decide;
    @Autowired PipelineForecast pipeline;
    @Autowired BarRelaxation barRelaxation;
    @Autowired PromptLibrary prompts;
    @Autowired ObjectMapper json;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;

    @Test
    void theAgentProposesAndOnlyTheRecruiterActs() {
        long goal = goalShortOfHires();
        long expired = candidateWithExpiredInvite(goal);
        int interviewsBefore = interviews.findByCandidate(expired).size();

        AgentRun run = askAgent.ask(goal);
        AgentRun done = awaitRun(run.id());
        assertThat(done.status()).isEqualTo(AgentRun.Status.DONE);
        assertThat(done.stopReason()).isEqualTo("Finished. 2 proposals saved.");
        assertThat(done.steps()).isEqualTo(2); // read, then propose: the numbers reach the AI before its "why"
        assertThat(done.model()).isEqualTo("fake"); // one model answered every step: named once
        assertThat(done.promptVersion()).isEqualTo("v2");
        String trace = jdbc.sql("SELECT trace::text FROM agent_run WHERE id = :id").param("id", run.id()).query(String.class).single();
        assertThat(trace).containsPattern("\"model\": ?\"fake\""); // each step's entries say which model answered
        assertThat(trace).contains("get_forecast").contains("get_biggest_drop").contains("\"option\": \"E1\"").contains("days_since_link_expired")
                .doesNotContain("Agent Candidate"); // no candidate name ever reaches the AI

        List<AgentAction> actions = agent.recentActions(goal, 10);
        assertThat(actions).hasSize(2).allMatch(a -> a.status() == AgentAction.Status.PROPOSED);
        AgentAction reminder = only(actions, AgentAction.Kind.INVITE_REMINDER);
        AgentAction relax = only(actions, AgentAction.Kind.RELAX_MUST_HAVE);
        assertThat(reminder.candidateId()).isEqualTo(expired);
        assertThat(reminder.what()).startsWith("Send Agent Candidate a new AI interview invite");
        assertThat(relax.criterion()).isEqualTo(OUTBOUND);
        // Nothing happened yet: no new invite, no draft.
        assertThat(interviews.findByCandidate(expired)).hasSize(interviewsBefore);
        assertThat(profiles.findLatest(goal).orElseThrow().isApproved()).isTrue();
        assertThat(http.getForObject("/dashboard?goal=" + goal, String.class))
                .contains("data-testid=\"agent-action\"").contains("Next: review the agent&#39;s 2 suggestions below.");

        // Approve the reminder: a new invite through the same use case, from our email template.
        assertThat(decide.approve(reminder.id()).status()).isEqualTo(AgentAction.Status.APPROVED);
        assertThat(interviews.findByCandidate(expired)).hasSize(interviewsBefore + 1)
                .first().satisfies(i -> assertThat(i.status()).isEqualTo(InterviewStatus.PENDING));
        assertThat(outbox.findByCandidate(expired)).filteredOn(m -> m.kind() == EmailKind.INTERVIEW_INVITE).hasSize(2);
        assertThatThrownBy(() -> decide.approve(reminder.id())).hasMessageContaining("already decided"); // a double click acts once
        assertThat(interviews.findByCandidate(expired)).hasSize(interviewsBefore + 1);

        // Approve the relaxation: it only starts a draft, which the recruiter still approves on the goal page.
        AgentAction relaxed = decide.approve(relax.id());
        assertThat(relaxed.status()).isEqualTo(AgentAction.Status.APPROVED);
        assertThat(relaxed.result()).contains("Draft v2 started");
        var draft = profiles.findLatest(goal).orElseThrow();
        assertThat(draft.isApproved()).isFalse();
        assertThat(draft.criteria()).filteredOn(c -> c.name().equals(OUTBOUND))
                .singleElement().satisfies(c -> assertThat(c.importance()).isEqualTo(Importance.NICE));
    }

    @Test
    void theSameProposalIsNeverWaitingTwiceAndAStaleOneDoesNothing() {
        long goal = goalShortOfHires();
        long expired = candidateWithExpiredInvite(goal);
        awaitRun(askAgent.ask(goal).id());
        AgentRun second = awaitRun(askAgent.ask(goal).id());
        assertThat(second.status()).isEqualTo(AgentRun.Status.DONE);
        assertThat(jdbc.sql("SELECT trace::text FROM agent_run WHERE id = :id").param("id", second.id()).query(String.class).single())
                .contains("Already proposed and waiting for the recruiter.");
        assertThat(agent.recentActions(goal, 10)).hasSize(2);

        // The candidate is rejected before the recruiter gets to the reminder: approving it now sends nothing.
        moveStage.move(expired, Stage.ROUND_1, Stage.REJECTED, "Withdrew", null);
        int interviewsBefore = interviews.findByCandidate(expired).size();
        AgentAction reminder = only(agent.recentActions(goal, 10), AgentAction.Kind.INVITE_REMINDER);
        AgentAction stale = decide.approve(reminder.id());
        assertThat(stale.status()).isEqualTo(AgentAction.Status.STALE);
        assertThat(stale.result()).contains("no longer waiting on an expired invite");
        assertThat(interviews.findByCandidate(expired)).hasSize(interviewsBefore);

        AgentAction relax = only(agent.recentActions(goal, 10), AgentAction.Kind.RELAX_MUST_HAVE);
        assertThat(decide.dismiss(relax.id()).status()).isEqualTo(AgentAction.Status.DISMISSED);
        assertThat(profiles.findLatest(goal).orElseThrow().isApproved()).isTrue();
    }

    @Test
    void codeLimitsHoldWhateverTheAiSays() {
        long goal = goalShortOfHires();

        // One run at a time per goal.
        AgentRun held = agent.startRun(goal).orElseThrow();
        assertThatThrownBy(() -> askAgent.ask(goal)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("already looking");
        agent.finishRun(held.id(), AgentRun.Status.DONE, 0, "test", null, "[]", null, null);

        // An AI that never finishes stops at 5 steps.
        AgentRun looping = runScripted(goal, "{\"calls\": [{\"tool\": \"get_forecast\"}]}");
        assertThat(looping.status()).isEqualTo(AgentRun.Status.DONE);
        assertThat(looping.steps()).isEqualTo(5);
        assertThat(looping.stopReason()).isEqualTo("Stopped at the limit of 5 steps. No proposals saved.");

        // An option it made up, or one it never read, is refused: nothing is saved.
        AgentRun madeUp = runScripted(goal, """
                {"calls": [{"tool": "propose", "option": "R1", "why": "Before reading."},
                           {"tool": "get_relax_options"},
                           {"tool": "propose", "option": "E7", "why": "Made up."},
                           {"tool": "finish", "summary": "Done."}]}
                """);
        // Code's line says so, whatever the AI's summary claims (review, 20 Dec).
        assertThat(madeUp.stopReason()).isEqualTo("Finished. No proposals saved (2 refused by code's checks).");
        assertThat(jdbc.sql("SELECT trace::text FROM agent_run WHERE id = :id").param("id", madeUp.id()).query(String.class).single())
                .contains("Unknown option 'R1'").contains("Unknown option 'E7'");
        assertThat(agent.recentActions(goal, 10)).isEmpty();

        // An answer that is not valid twice in a row fails the run.
        AgentRun broken = runScripted(goal, "{\"calls\": [{\"tool\": \"move_candidate\"}]}");
        assertThat(broken.status()).isEqualTo(AgentRun.Status.FAILED);
        assertThat(broken.stopReason()).contains("did not give a valid answer");

        // Proposing in the same answer as the read is refused: the AI has not seen the numbers yet. Next step it may.
        long expired = candidateWithExpiredInvite(goal);
        AgentRun eager = runScripted(goal, """
                {"calls": [{"tool": "get_expired_invites"},
                           {"tool": "propose", "option": "E1", "why": "Their link expired unopened."}]}
                """);
        assertThat(jdbc.sql("SELECT trace::text FROM agent_run WHERE id = :id").param("id", eager.id()).query(String.class).single())
                .contains("was read in this same answer").contains("\"proposed\": \"E1\"");
        assertThat(agent.recentActions(goal, 10)).singleElement()
                .satisfies(a -> assertThat(a.candidateId()).isEqualTo(expired));

        // Agent steps are never cached: the right answer depends on the goal's live data.
        assertThat(jdbc.sql("SELECT count(*) FROM llm_cache WHERE prompt_name = 'pipeline-agent'").query(Long.class).single())
                .isZero();
    }

    @Test
    void aRunAlwaysEndsEvenWhenSomethingUnexpectedBreaks() {
        long goal = goalShortOfHires();
        LlmClient exploding = new LlmClient() {
            @Override
            public String model() {
                return "exploding";
            }

            @Override
            public LlmResponse complete(LlmRequest request) {
                throw new AssertionError("not an exception the agent expects");
            }
        };
        PipelineAgent pipelineAgent = new PipelineAgent(agent, pipeline, barRelaxation, drops, interviews, candidates, prompts,
                new StructuredLlmCall(exploding, noCache(), json), json);
        AgentRun run = agent.startRun(goal).orElseThrow();
        assertThatThrownBy(() -> pipelineAgent.run(run.id())).isInstanceOf(AssertionError.class);
        AgentRun ended = agent.findRun(run.id()).orElseThrow();
        assertThat(ended.status()).isEqualTo(AgentRun.Status.FAILED);
        assertThat(agent.startRun(goal)).isPresent(); // the goal is not blocked
    }

    // --- helpers ---

    /** Runs the agent with an AI that always gives {@code answer}, and no cache. */
    private AgentRun runScripted(long goal, String answer) {
        Deque<String> unused = new ArrayDeque<>();
        LlmClient scripted = new LlmClient() {
            @Override
            public String model() {
                return "scripted";
            }

            @Override
            public LlmResponse complete(LlmRequest request) {
                unused.push(request.userContent());
                return new LlmResponse(answer, "scripted", request.promptVersion());
            }
        };
        PipelineAgent pipelineAgent = new PipelineAgent(agent, pipeline, barRelaxation, drops, interviews, candidates, prompts,
                new StructuredLlmCall(scripted, noCache(), json), json);
        AgentRun run = agent.startRun(goal).orElseThrow();
        pipelineAgent.run(run.id());
        return agent.findRun(run.id()).orElseThrow();
    }

    private static LlmCache noCache() {
        return new LlmCache() {
            @Override
            public Optional<LlmResponse> find(String key) {
                return Optional.empty();
            }

            @Override
            public void save(String key, String promptName, LlmResponse response) {
            }
        };
    }

    private AgentRun awaitRun(long runId) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> agent.findRun(runId).orElseThrow().status() != AgentRun.Status.RUNNING);
        return agent.findRun(runId).orElseThrow();
    }

    private static AgentAction only(List<AgentAction> actions, AgentAction.Kind kind) {
        return actions.stream().filter(a -> a.kind() == kind).findFirst().orElseThrow();
    }

    /** DashboardFlowTest's set-up: 4 people at screening would meet the bar if outbound were a nice-to-have. */
    private long goalShortOfHires() {
        long id = createGoal.create("Hire 20 SDRs, agent test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(id, "Alex Recruiter");
        candidate(id, Match.YES);
        for (int i = 0; i < 3; i++) {
            candidate(id, Match.PARTIAL);
        }
        long rejected = candidate(id, Match.PARTIAL);
        moveStage.move(rejected, Stage.APPLIED, Stage.REJECTED, "Outbound too thin", null);
        return id;
    }

    /** Screened, invited to the AI interview, and the link expired before they opened it. */
    private long candidateWithExpiredInvite(long goal) {
        long id = candidates.create(goal, "Agent Candidate", "agent." + System.nanoTime() + "@example.com", "f", "text").id();
        facts.addMissing(id, List.of(fact("B2B sales experience", Match.YES)));
        candidates.markFactsDone(id, "Agent Candidate");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        var interview = invite.invite(id);
        jdbc.sql("UPDATE interview SET expires_at = now() - interval '2 days' WHERE id = :id").param("id", interview.id()).update();
        interviews.expireUnused();
        return id;
    }

    private long candidate(long goal, Match outbound) {
        long id = candidates.create(goal, "Agent Pool", null, "f", "text").id();
        facts.addMissing(id, List.of(
                fact("B2B sales experience", Match.YES),
                fact(OUTBOUND, outbound),
                fact("Full-cycle sales (closing deals)", Match.YES),
                fact("Track record against a quota", Match.YES),
                fact("SaaS product knowledge", outbound == Match.YES ? Match.NO : Match.YES),
                fact("CRM tools (Salesforce, HubSpot)", Match.NO)));
        candidates.markFactsDone(id, "Agent Pool");
        return id;
    }

    private static ResumeFact fact(String criterion, Match match) {
        return new ResumeFact(criterion, match, "v", match == Match.NO ? null : "a quote", true, "v1", "fake");
    }
}
