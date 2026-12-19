package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.core.port.InterviewRepository;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.assertions.LocatorAssertions;

/** Phase 7 in a real browser: the agent proposes a new invite for an expired one; nothing is sent until approved. */
class AgentE2ETest extends E2eSupport {

    @Autowired JdbcClient jdbc;
    @Autowired InterviewRepository interviews;

    @Test
    void theRecruiterApprovesTheAgentsReminder() {
        long goalId = createApprovedGoal(3);
        long id = uploadResume(goalId, "agent.e2e@example.com");
        screen(id);
        invite(id);
        // Set-up only: the invite expires unopened (the app's own sweep would do this after 7 days).
        jdbc.sql("UPDATE interview SET expires_at = now() - interval '2 days' WHERE candidate_id = :id")
                .param("id", id).update();
        interviews.expireUnused();

        Locator reminder = page.locator("[data-testid=agent-action][data-kind=INVITE_REMINDER]");
        step("the agent proposes a new invite, and nothing is sent yet", () -> {
            page.navigate("/dashboard?goal=" + goalId);
            page.getByTestId("ask-agent").click();
            // The page refreshes every 3 s until the run ends.
            assertThat(reminder).hasAttribute("data-status", "PROPOSED",
                    new LocatorAssertions.HasAttributeOptions().setTimeout(WAIT_MS));
            assertThat(reminder).containsText("a new AI interview invite");
            assertThat(page.getByTestId("next")).containsText("Nothing happens until you approve");
        });
        step("approving it sends the invite through the app's own rules", () -> {
            reminder.getByTestId("approve-action").click();
            assertThat(reminder).hasAttribute("data-status", "APPROVED");
            assertThat(reminder.getByTestId("action-outcome")).containsText("New invite sent");
        });
        step("the candidate has a new open interview link", () -> {
            openCandidate(id);
            assertThat(page.getByTestId("interview-link")).isVisible();
        });
    }
}
