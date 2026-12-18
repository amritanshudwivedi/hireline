package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.microsoft.playwright.Locator;

/** The 7-minute demo, in a real browser: goal → approved profile → resumes → AI interview → round 2. */
class DemoPathE2ETest extends E2eSupport {

    @Test
    void fromGoalToRoundTwo() {
        long goalId = createApprovedGoal(3);
        long asha = uploadResume(goalId, "asha.demo@example.com");
        uploadResume(goalId, "ravi.demo@example.com");

        screen(asha);
        String link = invite(asha);
        takeInterview(link, GOOD_CALL);
        assertThat(awaitInterviewDecision(asha)).isEqualTo("ADVANCE");

        step("advance to round 2 with an interviewer and no reason", () -> {
            openCandidate(asha);
            assertThat(page.getByTestId("recommendation")).containsText("ADVANCE");
            Locator move = moveBox("ROUND_2");
            assertThat(move.getByTestId("override-warning")).hasCount(0);
            chooseInterviewer(move, "Kavya Menon");
            move.locator("button").click();
            assertThat(currentStage()).hasText("ROUND_2");
        });
        step("history shows the interviewer and no override", () -> {
            assertThat(lastHistoryRow()).containsText("Kavya Menon");
            assertThat(lastHistoryRow()).not().containsText("override");
        });
    }
}
