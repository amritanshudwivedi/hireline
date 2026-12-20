package com.hireline.app.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.candidate.ScreenCandidate;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.StageEventRepository;

/** The real paths record their calls: the goal's draft (no candidate), a screening (the candidate), and the page. */
@HireLineIntegrationTest
class UsageFlowTest {

    static final String RESUME = "Sold diagnostic lab software to hospitals in Chennai for four years. "
            + "Usage test " + System.nanoTime(); // unique: a cached answer from another test would be a cache hit

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired StageEventRepository events;
    @Autowired ScreenCandidate screen;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;
    @Autowired UsageMeter meter;

    /** A model id with a dot binds only in [brackets]: without them the price would be silently dropped. */
    @Test
    void theFallbacksPriceIsConfiguredUnderItsExactModelId() {
        assertThat(meter.priceOf("gpt-6.2-sol")).hasValueSatisfying(price ->
                assertThat(price.cost(1_000_000, 1_000_000)).isEqualByComparingTo("12.00"));
    }

    @Test
    void screeningIsRecordedPerCandidateAndAgainAsACacheHitAndThePageShowsIt() {
        long goal = createGoal.create("Hire 5 SDRs, usage test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(goal).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(goal, "Alex Recruiter");
        long first = candidate(goal, "usage.one@example.com");
        long second = candidate(goal, "usage.two@example.com"); // the same resume: its reading comes from the cache

        screen.screenInBackground(first);
        await().atMost(Duration.ofSeconds(10)).until(() -> rows(first, "PAID") == 1);
        screen.screenInBackground(second);
        await().atMost(Duration.ofSeconds(10)).until(() -> rows(second, "CACHE_HIT") == 1);

        var paid = jdbc.sql("SELECT feature, model, input_tokens, output_tokens, cost_usd FROM llm_usage "
                        + "WHERE candidate_id = :id").param("id", first)
                .query((rs, row) -> new Object[] {rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4),
                        rs.getBigDecimal(5)}).single();
        assertThat(paid[0]).isEqualTo("SCREENING");
        assertThat(paid[1]).isEqualTo("fake");
        assertThat((long) paid[2]).isPositive(); // estimated by the fake AI
        assertThat((long) paid[3]).isPositive();
        assertThat((java.math.BigDecimal) paid[4]).isEqualByComparingTo("0"); // the fake AI is free
        // The goal's draft is recorded too, about no candidate but for the goal; the screening is for the goal too.
        assertThat(jdbc.sql("SELECT count(*) FROM llm_usage WHERE feature = 'INTAKE_AND_PROFILE' AND candidate_id IS NULL "
                + "AND goal_id = :goal").param("goal", goal).query(Long.class).single()).isPositive();
        assertThat(jdbc.sql("SELECT goal_id FROM llm_usage WHERE candidate_id = :id").param("id", first)
                .query(Long.class).single()).isEqualTo(goal);

        String page = http.getForObject("/usage", String.class);
        assertThat(page).contains("data-testid=\"usage-total\"").contains("data-feature=\"SCREENING\"")
                .contains("Resume screening").contains("data-candidate=\"" + first + "\"")
                .contains("fake: $0 in, $0 out");
        assertThat(http.getForObject("/goals", String.class)).contains("data-testid=\"nav-usage\"");
        assertThat(goalRow(page, goal)).contains("No hires yet");

        // Cost per hire: what the goal spent ÷ its hires, and that rate times the target.
        jdbc.sql("INSERT INTO llm_usage (prompt_name, feature, model, outcome, goal_id, input_tokens, output_tokens, cost_usd) "
                + "VALUES ('pipeline-agent', 'PIPELINE_AGENT', 'priced', 'PAID', :goal, 1, 1, 3.000000)").param("goal", goal).update();
        jdbc.sql("UPDATE candidate SET stage = 'HIRED' WHERE id IN (:a, :b)").param("a", first).param("b", second).update();
        int target = goals.find(goal).orElseThrow().targetHires();
        String row = goalRow(http.getForObject("/usage", String.class), goal);
        assertThat(row).contains("2 of " + target).contains("$1.5000").contains("$" + "%.2f".formatted(1.5 * target));
    }

    /** The goal's row on the AI usage page. */
    private static String goalRow(String page, long goal) {
        int start = page.indexOf("data-goal=\"" + goal + "\"");
        assertThat(start).as("a row for goal " + goal).isPositive();
        return page.substring(start, page.indexOf("</tr>", start));
    }

    private long rows(long candidateId, String outcome) {
        return jdbc.sql("SELECT count(*) FROM llm_usage WHERE candidate_id = :id AND outcome = :outcome")
                .param("id", candidateId).param("outcome", outcome).query(Long.class).single();
    }

    private long candidate(long goal, String email) {
        long id = candidates.create(goal, "Usage " + email.substring(0, email.indexOf('@')), email, "f", RESUME).id();
        events.record(StageEvent.entry(id, Actor.RECRUITER, "Resume uploaded"));
        return id;
    }
}
