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
        // The goal's draft is recorded too, about no candidate.
        assertThat(jdbc.sql("SELECT count(*) FROM llm_usage WHERE feature = 'INTAKE_AND_PROFILE' AND candidate_id IS NULL")
                .query(Long.class).single()).isPositive();

        String page = http.getForObject("/usage", String.class);
        assertThat(page).contains("data-testid=\"usage-total\"").contains("data-feature=\"SCREENING\"")
                .contains("Resume screening").contains("data-candidate=\"" + first + "\"")
                .contains("fake: $0 in, $0 out");
        assertThat(http.getForObject("/goals", String.class)).contains("data-testid=\"nav-usage\"");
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
