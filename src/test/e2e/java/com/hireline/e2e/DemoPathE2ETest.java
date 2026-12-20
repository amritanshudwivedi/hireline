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
        step("the interview page shows the goal's own interview", () -> {
            page.navigate(link);
            assertThat(page.locator("h1")).hasText("Sales role-play");
            page.getByTestId("interview-consent").check();
            page.getByTestId("interview-start").click();
            assertThat(page.locator("#chat")).containsText("Meera (customer)");
        });
        takeInterview(link, GOOD_CALL);
        assertThat(awaitInterviewDecision(asha)).isEqualTo("ADVANCE");

        step("advance to round 2 with an interviewer and no reason", () -> {
            openCandidate(asha);
            assertThat(page.getByTestId("recommendation")).containsText("ADVANCE");
            Locator move = moveBox("ROUND_2");
            assertThat(move.getByTestId("override-warning")).hasCount(0);
            chooseInterviewer(move, "Kavya Menon");
            move.locator("button").click();
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_2");
        });
        step("history shows the interviewer and no override", () -> {
            assertThat(lastHistoryRow()).containsText("Kavya Menon");
            assertThat(lastHistoryRow()).not().containsText("override");
        });
        step("the dashboard shows hires, the gap and the hours estimate", () -> {
            page.navigate("/goals");
            page.getByTestId("nav-dashboard").click();
            assertThat(page.getByTestId("next")).isVisible();
            page.navigate("/dashboard?goal=" + goalId);
            assertThat(page.getByTestId("hired")).hasText("0");
            assertThat(page.getByTestId("target")).hasText("20");
            assertThat(page.getByTestId("gap-alert")).isVisible();
            assertThat(page.getByTestId("next")).containsText("short by about");
            assertThat(page.locator("[data-testid=funnel] tr[data-stage=ROUND_2] td").nth(1)).hasText("1");
            // The funnel chart: a bar per stage with how many reached it, and the hires against the target.
            assertThat(page.locator("[data-testid=funnel-chart] .funnel-bar[data-stage=ROUND_2]")).hasText("1");
            assertThat(page.locator("[data-testid=funnel-chart] .funnel-bar[data-stage=HIRED]")).hasText("0");
            assertThat(page.getByTestId("funnel-chart")).containsText("of 20 to hire");
            assertThat(page.getByTestId("hours-saved")).containsText("hours (estimate)");
        });
        step("the AI usage page counts the calls this path made, by feature", () -> {
            page.getByTestId("nav-usage").click();
            assertThat(page.getByTestId("usage-total")).isVisible();
            assertThat(page.locator("[data-testid=usage-feature][data-feature=SCREENING]")).isVisible();
            assertThat(page.locator("[data-testid=usage-feature][data-feature=INTAKE_AND_PROFILE]")).isVisible();
            var goalRow = page.locator("[data-testid=usage-goal][data-goal=\"" + goalId + "\"]");
            assertThat(goalRow.getByTestId("usage-goal-hired")).hasText("0 of 20");
            assertThat(goalRow.getByTestId("usage-goal-per-hire")).hasText("No hires yet");
        });
    }
}
