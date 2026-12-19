package com.hireline.app.goal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.RetryScreening;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.port.RoleProfileRepository;

/** A failed AI step can be tried again by the recruiter, and only a failed one. */
@HireLineIntegrationTest
class RetryFlowTest {

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired RetryDraft retryDraft;
    @Autowired RetryScreening retryScreening;
    @Autowired GoalRepository goals;
    @Autowired RoleProfileRepository profiles;
    @Autowired CandidateRepository candidates;
    @Autowired ResumeScoreRepository scores;
    @Autowired TestRestTemplate http;

    @Test
    void failedDraftIsTriedAgainFromTheGoalPage() {
        long id = drafted("Hire 4 SDRs, draft retry");
        goals.markDraftFailed(id, "AI provider unreachable or timed out");
        // A draft exists, so the retry runs the job again and replaces it in place.
        String page = http.getForObject("/goals/" + id, String.class);
        assertThat(page).contains("The AI could not draft this profile.").contains("Try again")
                .contains("AI provider unreachable");

        http.postForObject("/goals/" + id + "/draft/retry", null, String.class);
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        assertThat(goals.find(id).orElseThrow().aiDraftError()).isNull();
        assertThat(profiles.findLatest(id)).isPresent();
    }

    @Test
    void onlyAFailedDraftCanBeRetried() {
        long id = drafted("Hire 4 SDRs, not failed");
        assertThatThrownBy(() -> retryDraft.retry(id))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Only a failed draft");
    }

    @Test
    void failedReadingIsTriedAgainAndScored() {
        long goalId = drafted("Hire 4 SDRs, reading retry");
        review.approve(goalId, "Alex Recruiter");
        long candidateId = candidates.create(goalId, "Retry Me", null, "f", "Sold B2B SaaS for 5 years.").id();
        candidates.markFactsFailed(candidateId, "AI provider unreachable or timed out");

        assertThat(http.getForObject("/goals/" + goalId, String.class)).contains("could not be read"); // board
        assertThat(http.getForObject("/goals/" + goalId + "?view=list", String.class)).contains("Read again");
        String back = http.postForObject("/candidates/" + candidateId + "/screening/retry?back=goal", null, String.class);
        assertThat(back).contains("Ranked against approved profile");

        await().atMost(Duration.ofSeconds(10)).until(() ->
                candidates.find(candidateId).orElseThrow().aiFactsStatus() == AiFactsStatus.DONE);
        assertThat(scores.find(candidateId, 1)).isPresent();
        assertThatThrownBy(() -> retryScreening.retry(candidateId))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Only a failed reading");
    }

    private long drafted(String text) {
        long id = createGoal.create(text).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        return id;
    }
}
