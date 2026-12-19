package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.AriaRole;

/**
 * The interviewer as an actor, in a real browser: the recruiter takes the suggested interviewer, the candidate books,
 * the interviewer sends their verdict and transcript from their own page, and the recruiter sees both with the AI's
 * summary.
 */
class InterviewerE2ETest extends E2eSupport {

    static final String TRANSCRIPT = """
            Interviewer: I have five minutes. What is this about?
            Candidate: Before I explain anything, how do patients book appointments today?
            Candidate: Rather than a discount, we could start with a two week pilot on one calendar.
            Candidate: Sure, I will send you some details today.""";

    @Test
    void theInterviewerSendsTheirVerdictFromTheirOwnPage() {
        String[] interviewerName = new String[1];
        long goalId = createApprovedGoal(3);
        long id = uploadResume(goalId, "interviewer.e2e@example.com");
        screen(id);
        String link = invite(id);
        takeInterview(link, GOOD_CALL);
        assertThat(awaitInterviewDecision(id)).isEqualTo("ADVANCE");

        step("the move box suggests an interviewer with a reason, picked for the recruiter", () -> {
            openCandidate(id);
            Locator move = moveBox("ROUND_2");
            assertThat(move.getByTestId("interviewer-suggestion")).containsText("matches the round");
            assertThat(move.getByTestId("interviewer-suggestion")).containsText("in the next 7 days");
            assertThat(move.locator("select[name=interviewerId]")).not().hasValue("");
            interviewerName[0] = move.locator("select[name=interviewerId] option:checked").textContent().strip()
                    .split(" · ")[0];
            move.locator("button").click();
            assertThat(page.getByTestId("booking")).hasAttribute("data-state", "OPEN");
        });
        String bookingLink = java.net.URI.create(page.getByTestId("booking-link").inputValue()).getPath();
        String interviewerPage = java.net.URI.create(page.getByTestId("interviewer-link").inputValue()).getPath();
        assertThat(interviewerPage).startsWith("/interviewer/");

        step("the candidate books a time", () -> {
            page.navigate(bookingLink);
            page.getByTestId("slot").last().check();
            page.getByTestId("book").click();
            assertThat(page.getByTestId("booked")).containsText("IST");
        });
        step("the interviewer's page opens on Upcoming, with this candidate's booked time", () -> {
            page.navigate(interviewerPage);
            assertThat(page.getByTestId("tab-upcoming")).hasClass(java.util.regex.Pattern.compile("active"));
            assertThat(scheduleRow(id)).isVisible();
            page.getByTestId("tab-completed").click();
            assertThat(scheduleRow(id)).hasCount(0);
            page.getByTestId("tab-upcoming").click();
        });
        step("the recruiter picks the interviewer from the dropdown and sees the same schedule, read-only", () -> {
            page.navigate("/interviewers");
            Locator select = page.getByTestId("interviewer-select");
            String value = select.locator("option").filter(new Locator.FilterOptions().setHasText(interviewerName[0]))
                    .getAttribute("value");
            select.selectOption(value); // submits on change
            assertThat(page.locator("[data-testid=schedule-row][data-candidate=\"" + id + "\"]")).isVisible();
            assertThat(page.getByTestId("send-verdict")).hasCount(0);
        });
        step("the interviewer clicks the candidate in the list, reads the resume, and sends a verdict with the transcript", () -> {
            page.navigate(interviewerPage);
            scheduleRow(id).getByRole(AriaRole.LINK).last().click(); // the candidate's name
            Locator round = page.locator("#c" + id);
            assertThat(round).containsText("Booked: ");
            assertThat(round.getByTestId("interviewer-resume")).not().isEmpty(); // open by default
            round.getByTestId("verdict-STRONG_HIRE").check();
            round.getByTestId("interviewer-notes").fill("Calm under the price push-back.");
            round.getByTestId("interviewer-transcript").fill(TRANSCRIPT);
            round.getByTestId("send-verdict").click();
            assertThat(page.locator("#c" + id).getByTestId("feedback-sent")).containsText("Strong hire");
        });
        step("the recruiter sees the verdict, the notes and the AI summary; feedback is in", () -> {
            openCandidate(id);
            assertThat(page.getByTestId("interviewer-verdict")).hasText("Strong hire");
            assertThat(page.getByTestId("round-feedback")).containsText("Calm under the price push-back.");
            long until = System.currentTimeMillis() + WAIT_MS;
            while (page.getByTestId("round-summary").count() == 0) { // the summary arrives in the background
                if (System.currentTimeMillis() > until) {
                    throw new AssertionError("No AI summary within " + WAIT_MS / 1000 + " s.");
                }
                page.waitForTimeout(500);
                page.reload();
            }
            assertThat(page.getByTestId("round-summary")).containsText("AI-written summary");
            assertThat(page.getByTestId("round-status")).hasAttribute("data-status", "FEEDBACK_IN");
        });
    }

    private Locator scheduleRow(long candidateId) {
        return page.locator("[data-testid=schedule-row][data-candidate=\"" + candidateId + "\"]");
    }
}
