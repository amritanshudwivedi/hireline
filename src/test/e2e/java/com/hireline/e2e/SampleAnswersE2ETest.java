package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Demo profile: the sample-answer links fill the box; the candidate still sends it and the AI really replies. */
class SampleAnswersE2ETest extends E2eSupport {

    @Test
    void aSampleAnswerFillsTheBoxAndIsSentOnlyByTheCandidate() {
        long goalId = createApprovedGoal(3);
        long id = uploadResume(goalId, "sample.e2e@example.com");
        screen(id);
        String link = invite(id);

        step("start the interview and fill the box with a good answer", () -> {
            page.navigate(link);
            page.getByTestId("interview-consent").check();
            page.getByTestId("interview-start").click();
            page.getByTestId("sample-good").click();
            assertThat(page.getByTestId("interview-message")).not().isEmpty();
            assertThat(page.locator("#chat .turn.candidate")).hasCount(0); // filled, not sent
        });
        String good = page.getByTestId("interview-message").inputValue();

        step("the candidate sends it and the AI replies", () -> {
            page.getByTestId("interview-send").click();
            assertThat(page.locator("#chat")).hasAttribute("data-waiting", "false");
            assertThat(page.locator("#chat .turn.candidate")).hasCount(1);
            assertThat(page.locator("#chat .turn.candidate").first()).containsText(good);
        });
        step("the next sample fits the next part of the call", () -> {
            page.getByTestId("sample-bad").click();
            assertThat(page.getByTestId("interview-message")).not().isEmpty();
            assertThat(page.getByTestId("interview-message").inputValue()).isNotEqualTo(good);
        });
    }
}
