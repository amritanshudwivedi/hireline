package com.hireline.app.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

/** What a restart leaves behind, and what the startup catch-up does with it. */
@HireLineIntegrationTest
class CatchUpScreeningTest {

    @Autowired CatchUpScreening catchUp;
    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired ResumeFactRepository facts;
    @Autowired ResumeScoreRepository scores;
    @Autowired JdbcClient jdbc;

    @Test
    void finishesWhatARestartInterruptedAndLeavesTheRestAlone() throws IOException {
        long goalId = approvedGoal();
        String resume = new ClassPathResource("resumes/asha-verma.txt").getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        // Stuck "reading": the app stopped before the AI answered.
        long stuck = candidates.create(goalId, "stuck", null, "f", resume).id();
        // Read before scoring existed: every fact saved, no score.
        long unscored = candidates.create(goalId, "unscored", null, "f", resume).id();
        facts.addMissing(unscored, allFactsYes(goalId));
        candidates.markFactsDone(unscored, "unscored");
        // Failed for good: left alone so a broken provider is not retried on every restart.
        long failed = candidates.create(goalId, "failed", null, "f", resume).id();
        candidates.markFactsFailed(failed, "AI provider returned HTTP 401");
        long cacheRowsBefore = cacheRows();

        assertThat(candidates.findNeedingScreening()).contains(stuck, unscored).doesNotContain(failed);
        catchUp.run();

        await().atMost(Duration.ofSeconds(10)).until(() ->
                scores.find(stuck, 1).isPresent() && scores.find(unscored, 1).isPresent());
        assertThat(candidates.find(stuck).orElseThrow().aiFactsStatus()).isEqualTo(AiFactsStatus.DONE);
        assertThat(scores.find(unscored, 1).orElseThrow().score()).isEqualTo(100.0); // scored from saved facts
        assertThat(candidates.find(failed).orElseThrow().aiFactsStatus()).isEqualTo(AiFactsStatus.FAILED);
        assertThat(cacheRows()).isLessThanOrEqualTo(cacheRowsBefore + 1); // at most the stuck one's reading

        // Once caught up there is nothing left to do.
        assertThat(candidates.findNeedingScreening()).doesNotContain(stuck, unscored, failed);
    }

    private long approvedGoal() {
        long id = createGoal.create("Hire 6 SDRs for catch-up").id();
        await().atMost(Duration.ofSeconds(10))
                .until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(id, "Alex Recruiter");
        return id;
    }

    /** A trusted YES for every criterion of the goal's approved profile. */
    private List<ResumeFact> allFactsYes(long goalId) {
        return jdbc.sql("""
                SELECT c->>'name' FROM role_profile p, jsonb_array_elements(p.criteria) c
                WHERE p.goal_id = :goalId AND p.version = 1
                """)
                .param("goalId", goalId)
                .query(String.class)
                .list()
                .stream()
                .map(name -> new ResumeFact(name, Match.YES, "", "quote", true, "v1", "test"))
                .toList();
    }

    private long cacheRows() {
        return jdbc.sql("SELECT count(*) FROM llm_cache").query(Long.class).single();
    }
}
