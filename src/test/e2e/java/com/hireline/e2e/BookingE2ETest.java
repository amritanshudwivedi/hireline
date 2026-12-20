package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.microsoft.playwright.Locator;

/** Step 8 in a real browser: a move into round 2 opens a booking link; the candidate books a time. */
class BookingE2ETest extends E2eSupport {

    @Test
    void theCandidateBooksTheirRoundTwoInterview() {
        long goalId = createApprovedGoal(3);
        long id = uploadResume(goalId, "book.e2e@example.com");
        screen(id);
        String link = invite(id);
        takeInterview(link, GOOD_CALL);
        assertThat(awaitInterviewDecision(id)).isEqualTo("ADVANCE");

        step("moving into round 2 with an interviewer opens a booking link", () -> {
            openCandidate(id);
            Locator move = moveBox("ROUND_2");
            chooseInterviewer(move, "Arjun Bhatia");
            move.locator("button").click();
            assertThat(page.getByTestId("booking")).hasAttribute("data-state", "OPEN");
        });
        // An absolute link from hireline.public-base-url (maybe a recruiter's own app on 8080): keep only the path.
        String bookingLink = java.net.URI.create(page.getByTestId("booking-link").inputValue()).getPath();
        assertThat(bookingLink).startsWith("/book/");

        step("the candidate picks a time in IST and books it", () -> {
            page.navigate(bookingLink);
            assertThat(page.locator("body")).containsText("Arjun Bhatia");
            assertThat(page.locator("body")).containsText("Indian Standard Time");
            // The latest time offered, so it stays more than 24 hours away and can still be changed.
            page.getByTestId("slot").last().check();
            page.getByTestId("book").click();
            assertThat(page.getByTestId("booked")).containsText("IST");
            assertThat(page.getByTestId("booked")).containsText("with Arjun Bhatia");
        });
        step("the candidate changes the time from the same link", () -> {
            String before = page.getByTestId("booked").textContent();
            page.getByTestId("change-time").locator("summary").click();
            assertThat(page.getByTestId("change-time")).containsText("2 changes left");
            // The latest free time: the first may be under 24 hours away, where changes have closed.
            page.getByTestId("new-slot").last().check();
            page.getByTestId("change").click();
            assertThat(page.getByTestId("booked")).not().hasText(before);
            assertThat(page.getByTestId("change-time")).containsText("one more change left");
        });
        step("the candidate page shows the booking and the history line", () -> {
            openCandidate(id);
            assertThat(page.getByTestId("booking")).hasAttribute("data-state", "BOOKED");
            assertThat(page.getByTestId("history-booking").first()).containsText("Candidate booked Round 2 with Arjun Bhatia");
            assertThat(page.getByTestId("history-booking").last()).containsText("Candidate moved Round 2 with Arjun Bhatia from");
            assertThat(page.getByTestId("round-status")).hasAttribute("data-status", "BOOKED");
            assertThat(page.getByTestId("round-status")).containsText("interview booked for");
        });
        step("the recruiter saves the interviewer's feedback without moving the candidate", () -> {
            page.getByTestId("open-feedback").click(); // the recruiter's own box is a fallback, folded away
            page.getByTestId("feedback-text").fill("Clear discovery questions; rushed the pricing objection.");
            page.getByTestId("save-feedback").click();
            assertThat(page.getByTestId("round-status")).hasAttribute("data-status", "FEEDBACK_IN");
            assertThat(page.getByTestId("round-feedback")).containsText("rushed the pricing objection");
            assertThat(page.getByTestId("current-stage")).hasAttribute("data-stage", "ROUND_2");
        });
    }
}
