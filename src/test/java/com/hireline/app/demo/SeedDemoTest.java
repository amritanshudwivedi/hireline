package com.hireline.app.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.pipeline.BarRelaxation;
import com.hireline.app.pipeline.DropReport;
import com.hireline.app.pipeline.PipelineForecast;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.pipeline.Funnel;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scoring.ResumeScorer;

/**
 * The demo reset on a real Postgres. The demo profile gives this test its own Spring context and its own
 * database, so emptying it never touches the data of other tests.
 */
@HireLineIntegrationTest
@ActiveProfiles("demo")
class SeedDemoTest {

    @Autowired SeedDemo seedDemo;
    @Autowired com.hireline.app.agent.AskAgent askAgent;
    @Autowired PipelineForecast pipeline;
    @Autowired BarRelaxation barRelaxation;
    @Autowired DropReport drops;
    @Autowired CandidateRepository candidates;
    @Autowired InterviewRepository interviews;
    @Autowired ResumeScoreRepository scores;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;
    @Autowired BookingRepository bookings;
    @Autowired com.hireline.core.port.RoundFeedbackRepository roundFeedback;

    @Test
    void resetLoadsTheSameDemoEveryTime() {
        SeedDemo.Guide first = seedDemo.reset();
        List<String> before = snapshot();
        SeedDemo.Guide second = seedDemo.reset();

        // Ids keep counting (work on the old rows must not land on new ones); everything else is the same.
        assertThat(second.goalId()).isGreaterThan(first.goalId());
        assertThat(snapshot()).isEqualTo(before);
        assertThat(count("hiring_goal")).isEqualTo(4);
        assertThat(count("candidate")).isEqualTo(34 + 15 + 24);
        assertThat(jdbc.sql("SELECT email FROM candidate").query(String.class).list()).allMatch(e -> e.endsWith("@example.com"));
        // Kept: the interviewers. Nothing cached, no AI called; the seeded emails are all marked sent, so the
        // sender never takes one.
        assertThat(count("interviewer")).isEqualTo(7);
        assertThat(count("email_message")).isPositive();
        assertThat(jdbc.sql("SELECT DISTINCT status FROM email_message").query(String.class).list()).containsExactly("SENT");
        assertThat(count("llm_cache")).isZero();
        assertThat(jdbc.sql("SELECT DISTINCT prompt_version FROM resume_fact").query(String.class).list()).containsExactly("seed");
    }

    @Test
    void theForecastHasMeasuredRatesAHireGapAndOneSuggestionWorthOfferingAHireFor() {
        SeedDemo.Guide guide = seedDemo.reset();

        Funnel.Forecast f = pipeline.forecast(guide.goalId()).orElseThrow().forecast();
        assertThat(f.steps()).hasSize(6);
        assertThat(f.steps()).filteredOn(Funnel.Step::measured).extracting(s -> s.from())
                .containsExactly(Stage.APPLIED, Stage.SCREENED, Stage.ROUND_1, Stage.ROUND_2);
        assertThat(f.hired()).isEqualTo(3);
        assertThat(f.isShort()).isTrue();
        // Outbound brings back 4 people (about one hire); full-cycle only 1 (under half a hire), so it is left out.
        assertThat(barRelaxation.suggest(guide.goalId())).singleElement().satisfies(s -> {
            assertThat(s.criterion()).startsWith("Outbound prospecting");
            assertThat(s.addedPeople()).isEqualTo(4);
            assertThat(s.fromRejected()).isEqualTo(3);
        });
        assertThat(http.getForObject("/dashboard?goal=" + guide.goalId(), String.class))
                .contains("Early estimate, based on assumed rates for 2 of 6 steps.");
        // The Biggest drop card has a real reason: everyone rejected after Round 2 got "Do not hire" from its interviewer.
        DropReport.Card drop = drops.forGoal(guide.goalId()).orElseThrow();
        assertThat(drop.from()).isEqualTo(Stage.ROUND_2);
        assertThat(drop.why()).isEqualTo("3 of 3 rejected here got a \"Do not hire\" verdict.");
        // Code review: the notes are in each rejected candidate's History (they had no booking, so they are not on
        // the interviewer's page), and the card says so.
        assertThat(drop.fix()).startsWith("Read the interviewers' notes in those candidates' History");
        long rejected = jdbc.sql("SELECT id FROM candidate WHERE name = 'Aarti Mishra'").query(Long.class).single();
        assertThat(http.getForObject("/candidates/" + rejected, String.class))
                .contains("Interviewer feedback from Round 2").contains("Do not hire. Deal review: could not run the negotiation.");
        // Backdated history: the first moves happened weeks ago.
        assertThat(jdbc.sql("SELECT count(*) FROM stage_event WHERE created_at < now() - interval '25 days'")
                .query(Integer.class).single()).isPositive();
    }

    @Test
    void theTalkingPointsAreWhereTheGuideSays() {
        SeedDemo.Guide guide = seedDemo.reset();

        // Five resumes claim "excellent communicator"; the critical-to-hire item is still checked in the interview.
        assertThat(jdbc.sql("SELECT count(*) FROM candidate WHERE resume_text LIKE '%Excellent communicator%'")
                .query(Integer.class).single()).isEqualTo(5);
        long talker = guide.lowScoringCommunicator();
        assertThat(scores.find(talker, 1).orElseThrow().lines())
                .filteredOn(line -> line.criterion().equals(DemoData.COMMUNICATION))
                .singleElement().satisfies(line -> assertThat(line.note()).isEqualTo(ResumeScorer.CHECKED_IN_INTERVIEW));
        assertThat(candidates.find(talker).orElseThrow().stage()).isEqualTo(Stage.REJECTED);
        assertThat(interviews.findByCandidate(talker).getFirst().skillScores())
                .filteredOn(s -> s.skill().equals("Clarity of communication"))
                .singleElement().satisfies(s -> assertThat(s.score()).isEqualTo(2));

        assertThat(jdbc.sql("""
                SELECT recommendation FROM stage_event
                WHERE candidate_id = :id AND from_stage = 'ROUND_1' AND to_stage = 'ROUND_2'
                """).param("id", guide.advancedOnBorderline()).query(String.class).single()).isEqualTo("BORDERLINE");

        assertThat(guide.expiredInvites()).hasSize(2).allSatisfy(id -> {
            Interview invite = interviews.findByCandidate(id).getFirst();
            assertThat(invite.status()).isEqualTo(InterviewStatus.EXPIRED);
            assertThat(invite.startedAt()).isNull();
        });
        assertThat(candidates.find(guide.hired()).orElseThrow().stage()).isEqualTo(Stage.HIRED);

        // The interviewer's verdict from their own page, with a transcript and a seeded summary whose quotes are in it.
        var sent = roundFeedback.findByCandidate(guide.interviewerFeedback()).getFirst();
        assertThat(sent.verdict()).isEqualTo(com.hireline.core.candidate.HireVerdict.STRONG_HIRE);
        assertThat(sent.summaryStatus()).isEqualTo(com.hireline.core.candidate.RoundFeedback.SummaryStatus.DONE);
        assertThat(sent.model()).isEqualTo("seed");
        assertThat(http.getForObject("/candidates/" + guide.interviewerFeedback(), String.class))
                .contains("data-testid=\"round-summary\"").contains("data-status=\"FEEDBACK_IN\"");
        assertThat(http.getForObject(guide.interviewerPage(), String.class)).contains("data-testid=\"feedback-sent\"");

        // Step 11: the made-up company documents, and two questions on one candidate's Q&A page.
        assertThat(jdbc.sql("SELECT count(*) FROM company_doc").query(Integer.class).single()).isEqualTo(3);
        assertThat(http.getForObject(guide.askPage(), String.class)).contains("50 to 70 calls").contains("From: Team")
                .contains("passed this question to the recruiter");
        assertThat(http.getForObject("/candidates/" + guide.openBookingLink(), String.class)).contains("1 waiting for you");

        // Step 8: two booked human rounds still ahead, and one link still open.
        assertThat(guide.bookedInterviews()).hasSize(2).allSatisfy(id -> {
            Booking booked = bookings.findByCandidate(id).getFirst();
            assertThat(booked.status()).isEqualTo(Booking.Status.BOOKED);
            assertThat(booked.slot().start()).isAfter(Instant.now());
            assertThat(booked.forStage()).isEqualTo(candidates.find(id).orElseThrow().stage());
        });
        assertThat(bookings.findByCandidate(guide.openBookingLink()).getFirst().state(Instant.now()))
                .isEqualTo(Booking.State.OPEN);
        assertThat(http.getForObject("/candidates/" + guide.bookedInterviews().getFirst(), String.class))
                .contains("data-state=\"BOOKED\"").contains("data-testid=\"history-booking\"");

        // Everyone who left round 1 has a scored AI interview from the seed.
        assertThat(jdbc.sql("""
                SELECT count(*) FROM stage_event e WHERE e.from_stage = 'ROUND_1' AND NOT EXISTS (
                    SELECT 1 FROM interview i WHERE i.candidate_id = e.candidate_id
                      AND i.scoring_status = 'DONE' AND i.prompt_version = 'seed')
                """).query(Integer.class).single()).isZero();
    }

    @Test
    void theOtherGoalsEachShowTheirOwnScenario() {
        seedDemo.reset();
        long ae = goalId(DemoGoals.ACCOUNT_EXECUTIVE);
        long inside = goalId(DemoGoals.INSIDE_SALES);
        long cs = goalId(DemoGoals.CUSTOMER_SUCCESS);

        // Account Executive: nearly done and on track, finalists with verdicts in, nothing to relax.
        Funnel.Forecast aeForecast = pipeline.forecast(ae).orElseThrow().forecast();
        assertThat(aeForecast.hired()).isEqualTo(4);
        assertThat(aeForecast.isShort()).isFalse();
        assertThat(barRelaxation.suggest(ae)).isEmpty();
        // Its lowest step moves 86% on: the card says there is no big drop (and Inside Sales still shows one).
        assertThat(http.getForObject("/dashboard?goal=" + ae, String.class)).contains("data-testid=\"drop-none\"")
                .doesNotContain("data-testid=\"drop-why\"");
        assertThat(http.getForObject("/dashboard?goal=" + inside, String.class)).contains("data-testid=\"drop-why\"")
                .doesNotContain("data-testid=\"drop-none\"");
        // Code review: the agent's get_biggest_drop says the same as the card, so its summary cannot call 86% a drop.
        long run = askAgent.ask(ae).id();
        String trace = awaitTrace(run);
        assertThat(trace).contains("No big drop: every step moves at least 80% of people on");
        assertThat(jdbc.sql("""
                SELECT c.name || ' ' || f.verdict FROM round_feedback f JOIN candidate c ON c.id = f.candidate_id
                WHERE c.goal_id = :goal AND c.stage = 'ROUND_3' ORDER BY c.name
                """).param("goal", ae).query(String.class).list())
                .containsExactly("Maya Krishnan STRONG_HIRE", "Sahil Kohli WEAK_HIRE");

        // Inside Sales: behind; most screening rejects lack SaaS alone, so relaxing it is offered (about one hire)
        // and the Biggest drop card points at screening.
        assertThat(pipeline.forecast(inside).orElseThrow().forecast().isShort()).isTrue();
        assertThat(barRelaxation.suggest(inside)).singleElement().satisfies(s -> {
            assertThat(s.criterion()).isEqualTo("SaaS sales experience");
            assertThat(s.addedPeople()).isEqualTo(7);
            assertThat(s.fromRejected()).isEqualTo(6);
        });
        DropReport.Card drop = drops.forGoal(inside).orElseThrow();
        assertThat(drop.from()).isEqualTo(Stage.APPLIED);
        assertThat(drop.why()).contains("SaaS sales experience");
        // Code review: everyone past screening meets every must-have, as their screening reason says.
        assertThat(jdbc.sql("""
                SELECT count(*) FROM candidate c JOIN resume_score s ON s.candidate_id = c.id
                WHERE c.stage NOT IN ('APPLIED', 'REJECTED') AND NOT s.must_haves_met
                """).query(Integer.class).single()).isZero();
        // The AI interview in the states the SDR goal lacks.
        assertThat(interviewOf("Kunal Bansal")).satisfies(i -> {
            assertThat(i.manipulationSuspected()).isTrue();
            assertThat(i.decision()).isEqualTo(com.hireline.core.interview.Decision.BORDERLINE);
        });
        assertThat(interviewOf("Ritika Sood")).satisfies(i -> {
            assertThat(i.endedBy()).isEqualTo(com.hireline.core.interview.EndedBy.TIME_LIMIT);
            assertThat(i.skillScores()).filteredOn(com.hireline.core.interview.SkillScore::notReached)
                    .extracting(com.hireline.core.interview.SkillScore::skill).containsExactly("Asking for next steps");
        });
        assertThat(interviewOf("Nisha Malik")).satisfies(i -> {
            assertThat(i.status()).isEqualTo(InterviewStatus.PENDING);
            assertThat(i.expiresAt()).isAfter(Instant.now());
        });

        // Customer Success: just started, the intake answered and a draft waiting for approval, no candidates.
        assertThat(jdbc.sql("SELECT count(*) FROM candidate WHERE goal_id = :g").param("g", cs).query(Integer.class)
                .single()).isZero();
        assertThat(jdbc.sql("SELECT approved_at IS NULL FROM role_profile WHERE goal_id = :g").param("g", cs)
                .query(Boolean.class).single()).isTrue();
        assertThat(http.getForObject("/goals/" + cs, String.class)).contains("Customer call role-play")
                .contains("How many clinic accounts");
        assertThat(http.getForEntity("/dashboard?goal=" + cs, String.class).getStatusCode().is2xxSuccessful()).isTrue();

        // Emails: what each step sent, all marked sent; a rejection only to people who applied or reached round 1.
        assertThat(kinds("Rhea Sharma")).contains("INTERVIEW_INVITE", "INTERVIEW_SCORED", "OFFER");
        assertThat(kinds("Fatima Sheikh")).containsExactly("THANK_YOU", "REJECTION");
        assertThat(kinds("Omkar Patil")).isEmpty();
        assertThat(kinds("Maya Krishnan")).contains("NEXT_ROUND", "INTERVIEWER_VERDICT");

        // AI usage: every goal has spend (priced at the configured price), so the page compares them.
        assertThat(jdbc.sql("SELECT count(DISTINCT goal_id) FROM llm_usage WHERE cost_usd > 0").query(Integer.class)
                .single()).isEqualTo(4);
        assertThat(http.getForObject("/usage", String.class)).contains("Inside Sales Representative");
    }

    /** The run's trace once it has ended (the agent runs in the background). */
    private String awaitTrace(long runId) {
        for (int i = 0; i < 100; i++) {
            String status = jdbc.sql("SELECT status FROM agent_run WHERE id = :id").param("id", runId)
                    .query(String.class).single();
            if (!status.equals("RUNNING")) {
                return jdbc.sql("SELECT trace::text FROM agent_run WHERE id = :id").param("id", runId)
                        .query(String.class).single();
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("The agent run did not end");
    }

    private long goalId(String role) {
        return jdbc.sql("SELECT id FROM hiring_goal WHERE role = :r").param("r", role).query(Long.class).single();
    }

    private Interview interviewOf(String name) {
        long id = jdbc.sql("SELECT id FROM candidate WHERE name = :n").param("n", name).query(Long.class).single();
        return interviews.findByCandidate(id).getFirst();
    }

    private List<String> kinds(String name) {
        return jdbc.sql("""
                SELECT e.kind FROM email_message e JOIN candidate c ON c.id = e.candidate_id
                WHERE c.name = :n ORDER BY e.created_at, e.id
                """).param("n", name).query(String.class).list();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    /** What must be the same after every reset, in seed order (ids, tokens and timestamps are not). */
    private List<String> snapshot() {
        return jdbc.sql("""
                SELECT c.name || ' ' || c.stage || ' ' || s.score || ' ' || s.must_haves_met
                       || ' ' || (SELECT count(*) FROM stage_event e WHERE e.candidate_id = c.id)
                       || ' ' || coalesce((SELECT string_agg(i.status || '/' || coalesce(i.decision, '-'), ',')
                                           FROM interview i WHERE i.candidate_id = c.id), '')
                FROM candidate c JOIN resume_score s ON s.candidate_id = c.id ORDER BY c.id
                """).query(String.class).list();
    }
}
