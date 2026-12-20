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
        assertThat(count("hiring_goal")).isEqualTo(1);
        assertThat(count("candidate")).isEqualTo(34);
        assertThat(jdbc.sql("SELECT email FROM candidate").query(String.class).list()).allMatch(e -> e.endsWith("@example.com"));
        // Kept: the interviewers. Nothing sent, nothing cached, no AI called.
        assertThat(count("interviewer")).isEqualTo(7);
        assertThat(count("email_message")).isZero();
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
