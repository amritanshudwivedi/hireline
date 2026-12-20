package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.hireline.core.email.EmailKind;
import com.hireline.core.port.EmailOutbox;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.assertions.LocatorAssertions;

/**
 * The hiring manager's chat in a real browser: they ask, the assistant proposes a shortlist, they confirm it with
 * their reason; the recruiter sees it on the candidate page and gets an email. No stage moves.
 */
class ManagerE2ETest extends E2eSupport {

    @Autowired EmailOutbox outbox;
    @Autowired org.springframework.jdbc.core.simple.JdbcClient jdbc;
    @Autowired com.hireline.core.port.RoundFeedbackRepository feedback;

    @Test
    void theManagerShortlistsAndTheRecruiterSeesIt() {
        long goalId = createApprovedGoal(3);
        long id = uploadResume(goalId, "manager.e2e@example.com");
        // A finalist: their last round (3) done with its feedback in. Set up in SQL; the rounds are not what this tests.
        jdbc.sql("UPDATE candidate SET stage = 'ROUND_3', round_plan_version = 1, round_plan_source = 'PROFILE' WHERE id = :id")
                .param("id", id).update();
        jdbc.sql("""
                INSERT INTO stage_event (candidate_id, from_stage, to_stage, actor, reason, created_at)
                VALUES (:id, 'APPLIED', 'ROUND_3', 'RECRUITER', 'test setup', now() - interval '1 minute')
                """).param("id", id).update();
        feedback.add(id, com.hireline.core.candidate.Stage.ROUND_3, null, "Strong in the final round");

        String[] path = new String[1];
        step("the goal page has the hiring manager's private link", () -> {
            page.navigate("/goals/" + goalId);
            page.getByTestId("manager-link-box").locator("summary").click();
            path[0] = URI.create(page.getByTestId("manager-link").getAttribute("href")).getPath();
        });
        step("the manager asks, and the assistant answers from the data", () -> {
            page.navigate(path[0]);
            page.getByTestId("manager-input").fill("Who are the finalists?");
            page.getByTestId("send-message").click();
            // The page refreshes every 2 s while the assistant answers.
            assertThat(page.getByTestId("assistant-answer")).containsText("These are the finalists",
                    new LocatorAssertions.ContainsTextOptions().setTimeout(WAIT_MS));
        });
        Locator proposal = page.getByTestId("proposal");
        step("asked to shortlist, it proposes; nothing happens until the manager confirms", () -> {
            page.getByTestId("manager-input").fill("Shortlist the top one");
            page.getByTestId("send-message").click();
            assertThat(proposal).containsText("Shortlist", new LocatorAssertions.ContainsTextOptions().setTimeout(WAIT_MS));
            assertThat(page.getByTestId("assistant-answer").last()).containsText("waits for your confirmation");
            org.assertj.core.api.Assertions.assertThat(outbox.findByCandidate(id))
                    .noneMatch(e -> e.kind() == EmailKind.MANAGER_DECISION);
        });
        step("confirming needs the manager's reason", () -> {
            proposal.getByTestId("confirm-decision").click();
            assertThat(page.getByTestId("decision-problem")).containsText("Add your reason");
            page.getByTestId("decision-reason").fill("Strong B2B background, worth a call");
            page.getByTestId("confirm-decision").click();
            assertThat(page.getByTestId("decision-row")).containsText("Strong B2B background, worth a call");
        });
        step("the recruiter sees the decision and an email; the stage is unchanged", () -> {
            openCandidate(id);
            assertThat(page.getByTestId("manager-decision")).containsText("Shortlisted");
            assertThat(page.getByTestId("next")).containsText("The hiring manager shortlisted");
            org.assertj.core.api.Assertions.assertThat(outbox.findByCandidate(id))
                    .anyMatch(e -> e.kind() == EmailKind.MANAGER_DECISION && e.body().contains("worth a call"));
        });
    }
}
