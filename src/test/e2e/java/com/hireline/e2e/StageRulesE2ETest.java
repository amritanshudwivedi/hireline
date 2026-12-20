package com.hireline.e2e;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.microsoft.playwright.Locator;

/** Overrides, reject and undo, and the two stage rules from the review of 8804fd4. */
class StageRulesE2ETest extends E2eSupport {

    /** Any value: Thymeleaf writes required="required". */
    private static final Pattern ANY = Pattern.compile(".*");

    @Test
    void advancingAgainstARejectNeedsAReasonAndIsRecordedAsAnOverride() {
        long id = uploadResume(createApprovedGoal(3), "override@example.com");
        screen(id);
        takeInterview(invite(id), WEAK_CALL);
        assertThat(awaitInterviewDecision(id)).isEqualTo("REJECT");

        step("without a reason the page does not submit", () -> {
            openCandidate(id);
            Locator move = moveBox("ROUND_2");
            assertThat(move.getByTestId("override-warning")).isVisible();
            assertThat(move.locator("textarea[name=reason]")).hasAttribute("required", ANY);
            chooseInterviewer(move, "Kavya Menon");
            move.locator("button").click();
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_1");
        });
        step("without a reason the server refuses too", () -> {
            var response = postMove(id, "ROUND_1", "ROUND_2", null);
            assertThat(response.text()).contains("goes against the AI interview&#39;s recommendation");
            openCandidate(id);
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_1");
        });
        step("with a reason it moves and is saved as an override", () -> {
            Locator move = moveBox("ROUND_2");
            chooseInterviewer(move, "Kavya Menon");
            move.locator("textarea[name=reason]").fill("Strong references from her last manager.");
            move.locator("button").click();
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_2");
            assertThat(lastHistoryRow()).containsText("override of REJECT");
            assertThat(lastHistoryRow()).containsText("Strong references from her last manager.");
        });
    }

    @Test
    void rejectNeedsAReasonAndUndoCancelsTheUnsentRejectionEmail() {
        long id = uploadResume(createApprovedGoal(3), "undo@example.com");
        screen(id);
        invite(id); // reached round 1, so a rejection email is due

        step("reject without a reason does not submit", () -> {
            openCandidate(id);
            moveBox("REJECTED").getByTestId("open-reject").click(); // the Reject button opens its own panel with a reason box
            moveBox("REJECTED").getByTestId("reject").click();
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_1");
        });
        step("the AI drafts feedback for the candidate, and the recruiter edits it", () -> {
            moveBox("REJECTED").locator("textarea[name=reason]").fill("Not available to start this quarter.");
            moveBox("REJECTED").getByTestId("draft-feedback").click();
            assertThat(page.getByTestId("feedback-drafted")).isVisible(); // the form reopens with the AI's draft
            assertThat(page.getByTestId("feedback-for-candidate")).not().hasValue("");
            assertThat(moveBox("REJECTED").locator("textarea[name=reason]")).hasValue("Not available to start this quarter.");
            page.getByTestId("feedback-for-candidate").fill("- Show your outbound calling results on your resume.");
        });
        step("reject with a reason: the rejection email carries the recruiter's feedback, never the reason", () -> {
            moveBox("REJECTED").getByTestId("reject").click();
            assertThat(currentStage()).hasAttribute("data-stage", "REJECTED");
            assertThat(rejectionEmail()).hasAttribute("data-status", "QUEUED");
            assertThat(rejectionEmail()).containsText("Show your outbound calling results on your resume.");
            assertThat(rejectionEmail()).not().containsText("Not available to start this quarter.");
        });
        step("undo the rejection: back to round 1 and the email is cancelled", () -> {
            Locator undo = moveBox("ROUND_1");
            undo.locator("textarea[name=reason]").fill("Rejected the wrong candidate.");
            undo.locator("button").click();
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_1");
            assertThat(rejectionEmail()).hasAttribute("data-status", "CANCELLED");
        });
    }

    @Test
    void roundOneCannotBeEnteredWithoutTheInvite() {
        long id = uploadResume(createApprovedGoal(3), "noinvite@example.com");
        screen(id);

        step("a direct SCREENED to ROUND_1 move is refused", () -> {
            var response = postMove(id, "SCREENED", "ROUND_1", null);
            assertThat(response.text()).contains("to move a screened candidate into round 1");
        });
        step("the candidate is still screened, with no interview", () -> {
            openCandidate(id);
            assertThat(currentStage()).hasAttribute("data-stage", "SCREENED");
            assertThat(page.getByTestId("interview-link")).hasCount(0);
        });
    }

    @Test
    void afterAReInviteTheOldVerdictNoLongerCounts() {
        long id = uploadResume(createApprovedGoal(3), "reinvite@example.com");
        screen(id);
        takeInterview(invite(id), WEAK_CALL);
        assertThat(awaitInterviewDecision(id)).isEqualTo("REJECT");

        step("invite again", () -> {
            openCandidate(id);
            assertThat(page.getByTestId("recommendation")).containsText("REJECT");
            page.getByTestId("invite-again").click();
            assertThat(page.getByTestId("interview-link")).isVisible();
        });
        step("no recommendation until the new interview is scored", () -> {
            assertThat(page.getByTestId("recommendation")).hasCount(0);
            Locator move = moveBox("ROUND_2");
            assertThat(move.getByTestId("override-warning")).hasCount(0);
            assertThat(move.locator("textarea[name=reason]")).not().hasAttribute("required", ANY);
        });
        step("advancing needs no reason and is not an override", () -> {
            Locator move = moveBox("ROUND_2");
            chooseInterviewer(move, "Kavya Menon");
            move.locator("button").click();
            assertThat(currentStage()).hasAttribute("data-stage", "ROUND_2");
            assertThat(lastHistoryRow()).not().containsText("override");
        });
    }

    private Locator rejectionEmail() {
        return page.locator("[data-testid=email-row][data-kind=REJECTION]");
    }
}
