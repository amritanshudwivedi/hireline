package com.hireline.app.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.email.RetryEmail;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailStatus;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.RejectionFeedbackDrafts;
import com.hireline.core.candidate.RejectionFeedbackDraft;

/**
 * Phase 5b.1: emails on stage moves. Addresses are on example.com, which is reserved and reaches no one;
 * in tests nothing leaves the JVM (RecordingEmailSender).
 */
@HireLineIntegrationTest
class StageEmailsTest {

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired MoveStage moveStage;
    @Autowired InviteToInterview invite;
    @Autowired InterviewerRepository interviewers;
    @Autowired EmailOutbox outbox;
    @Autowired TestRestTemplate http;
    @Autowired RetryEmail retryEmail;
    @Autowired JdbcClient jdbc;
    @Autowired DraftRejectionFeedback draftFeedback;
    @Autowired RejectionFeedbackDrafts feedbackDrafts;

    @Test
    void movingIntoAHumanRoundQueuesTheNextRoundEmailFifteenMinutesLater() {
        long id = inRoundOne("next@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, "Good call.", kavya());

        EmailMessage email = only(id, EmailKind.NEXT_ROUND);
        assertThat(email.status()).isEqualTo(EmailStatus.QUEUED);
        assertThat(email.toAddress()).isEqualTo("next@example.com");
        assertThat(email.subject()).isEqualTo("Next step: round 2 for Sales Development Representative");
        assertThat(email.body()).contains("Round 2: Deal review").contains("With: Kavya Menon, Sales manager")
                .contains("What it covers: Runs a mock deal end to end").contains("/privacy/")
                .doesNotContain("Good call."); // round notes are internal
        assertThat(email.sendAfter()).isBetween(Instant.now().plus(Duration.ofMinutes(14)), Instant.now().plus(Duration.ofMinutes(16)));
    }

    @Test
    void rejectionWaitsADayNeverShowsTheReasonAndUndoCancelsIt() {
        long id = inRoundOne("reject@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "Weak objection handling", null);

        EmailMessage rejection = only(id, EmailKind.REJECTION);
        assertThat(rejection.body()).contains("not to move forward").doesNotContain("Weak objection handling");
        assertThat(rejection.sendAfter()).isAfter(Instant.now().plus(Duration.ofHours(23)));

        moveStage.move(id, Stage.REJECTED, Stage.ROUND_1, "Rejected the wrong candidate", null);
        assertThat(only(id, EmailKind.REJECTION).status()).isEqualTo(EmailStatus.CANCELLED);
    }

    /** The AI drafts feedback, the recruiter edits it, and the rejection email carries the recruiter's text only. */
    @Test
    void aRejectionCarriesTheFeedbackTheRecruiterApproved() {
        long id = inRoundOne("feedback@example.com");
        java.util.UUID run = draftFeedback.start(id).orElseThrow();
        assertThat(draftFeedback.start(id)).as("a double click starts one draft").isEmpty();
        draftFeedback.draft(id, run);
        RejectionFeedbackDraft draft = feedbackDrafts.find(id).orElseThrow();
        assertThat(draft.status()).isEqualTo(RejectionFeedbackDraft.Status.DONE);
        assertThat(draft.draft()).startsWith("- ").contains("outbound prospecting");
        assertThat(draft.promptVersion()).isEqualTo("v1");

        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "Weak objection handling", null,
                "- Show your cold-calling results on your resume.");

        assertThat(only(id, EmailKind.REJECTION).body())
                .contains("not to move forward with your application.\n\nA few notes from us that may help you:\n\n"
                        + "- Show your cold-calling results on your resume.\n\nWe appreciate")
                .doesNotContain("Weak objection handling").doesNotContain("outbound prospecting"); // the AI's draft was replaced
    }

    /** The page's button: drafted in the background, then shown to the recruiter. */
    @Test
    void draftWithAiFromThePageFinishesInTheBackground() {
        long id = inRoundOne("draft-button@example.com");
        http.postForObject("/candidates/" + id + "/rejection-feedback", null, String.class);
        await().atMost(Duration.ofSeconds(10)).until(() -> feedbackDrafts.find(id)
                .map(d -> d.status() != RejectionFeedbackDraft.Status.DRAFTING).orElse(false));
        assertThat(feedbackDrafts.find(id).orElseThrow().status()).isEqualTo(RejectionFeedbackDraft.Status.DONE);
    }

    /** A draft belongs to the stage it was written in: a move clears it, so a later reject never sends it unasked. */
    @Test
    void aMoveClearsTheDraft() {
        long id = inRoundOne("cleared@example.com");
        java.util.UUID run = draftFeedback.start(id).orElseThrow();
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, kavya());
        assertThat(feedbackDrafts.find(id)).isEmpty();
        java.util.UUID newRun = draftFeedback.start(id).orElseThrow();
        draftFeedback.draft(id, run); // the call from before the move lands late: it saves nowhere
        assertThat(feedbackDrafts.find(id).orElseThrow().status()).isEqualTo(RejectionFeedbackDraft.Status.DRAFTING);
        draftFeedback.draft(id, newRun);
        assertThat(feedbackDrafts.find(id).orElseThrow().status()).isEqualTo(RejectionFeedbackDraft.Status.DONE);
        moveStage.move(id, Stage.ROUND_2, Stage.ROUND_3, null, kavya());
        assertThat(feedbackDrafts.find(id)).isEmpty();
        assertThat(http.getForObject("/candidates/" + id, String.class)).contains("Draft with AI")
                .doesNotContain("outbound prospecting, so make");
    }

    /** "Draft again" sends the last draft, so the AI writes another version (and the call is still cached by input). */
    @Test
    void draftAgainAsksForAnotherVersion() {
        long id = inRoundOne("again@example.com");
        draftFeedback.draft(id, draftFeedback.start(id).orElseThrow());
        assertThat(draftFeedback.start(id)).isPresent();
        assertThat(feedbackDrafts.find(id).orElseThrow().draft()).as("the last draft stays while the next is written")
                .contains("outbound prospecting");
        assertThat(draftFeedback.input(candidates.find(id).orElseThrow(), feedbackDrafts.find(id).orElseThrow().draft()).text())
                .contains("\"previous_draft\"").contains("outbound prospecting");
    }

    /** A draft cut off by a restart is FAILED at startup, so the form offers Draft again; a slow one is never cut off. */
    @Test
    void aRestartFailsADraftItCutOff() {
        long id = inRoundOne("stuck@example.com");
        draftFeedback.start(id);
        jdbc.sql("UPDATE rejection_feedback_draft SET created_at = now() - interval '10 minutes' WHERE candidate_id = :id")
                .param("id", id).update();
        assertThat(draftFeedback.current(id).orElseThrow().status()).as("slow, not stuck").isEqualTo(RejectionFeedbackDraft.Status.DRAFTING);
        feedbackDrafts.failInterrupted();
        assertThat(http.getForObject("/candidates/" + id + "/rejection-feedback", String.class)).contains("\"FAILED\"");
        assertThat(draftFeedback.start(id)).isPresent();
    }

    /** A draft written from facts that changed since (here the goal's role was renamed) is not offered any more. */
    @Test
    void aDraftFromChangedFactsIsNotShown() {
        long id = inRoundOne("changed-facts@example.com");
        draftFeedback.draft(id, draftFeedback.start(id).orElseThrow());
        assertThat(draftFeedback.current(id)).isPresent();
        long goalId = candidates.find(id).orElseThrow().goalId();
        jdbc.sql("UPDATE hiring_goal SET role = 'Account Executive' WHERE id = :id").param("id", goalId).update();
        assertThat(draftFeedback.current(id)).isEmpty();
        jdbc.sql("UPDATE hiring_goal SET role = 'Sales Development Representative' WHERE id = :id").param("id", goalId).update();
    }

    /** The browser counts a line break as one character; so does the limit. */
    @Test
    void lineBreaksCountAsTheBrowserCountsThem() {
        long id = inRoundOne("crlf@example.com");
        String feedback = ("x".repeat(99) + "\r\n").repeat(12); // 1200 as the textarea counts it, 1212 as sent
        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "No", null, feedback);
        assertThat(only(id, EmailKind.REJECTION).body()).contains("x".repeat(99) + "\n" + "x".repeat(99));
    }

    @Test
    void aRejectionWithoutFeedbackReadsAsBefore() {
        long id = inRoundOne("nofeedback@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "Weak objection handling", null, "  ");

        assertThat(only(id, EmailKind.REJECTION).body())
                .contains("not to move forward with your application.\n\nWe appreciate").doesNotContain("A few notes");
    }

    @Test
    void feedbackOverTheLimitIsRefusedAndNothingMoves() {
        long id = inRoundOne("long-feedback@example.com");
        assertThatThrownBy(() -> moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "No", null, "x".repeat(1201)))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("over 1200 characters");
        assertThat(candidates.find(id).orElseThrow().stage()).isEqualTo(Stage.ROUND_1);
    }

    /** The AI gets what the candidate may be told: no name, address, resume text, reasons or scores as numbers. */
    @Test
    void theAiGetsOnlyWhatTheCandidateMayBeTold() {
        long id = inRoundOne("ai-input@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, "Private note on the decision", kavya());
        String input = draftFeedback.input(candidates.find(id).orElseThrow(), null).text();

        assertThat(input).contains("\"role\":\"Sales Development Representative\"").contains("interview round 2")
                .containsPattern("\\{\"requirement\":\"[^\"]+\",\"required\":\"(yes|no)\",\"shown_on_resume\":") // fixed order
                .doesNotContain("Email Candidate").doesNotContain("ai-input@example.com")
                .doesNotContain("Private note on the decision").doesNotContain("\"text\"");
    }

    /** A recruiter-uploaded CV that never heard from us gets no rejection email, so no feedback is drafted. */
    @Test
    void noFeedbackForSomeoneTheRejectionEmailDoesNotReach() {
        long id = candidates.create(goal(), "Never Contacted", "never@example.com", "f", "text").id();
        assertThat(draftFeedback.start(id)).isEmpty();
        assertThat(http.getForObject("/candidates/" + id, String.class)).doesNotContain("data-testid=\"reject-feedback\"");
        assertThat(http.getForObject("/candidates/" + inRoundOne("offered@example.com"), String.class))
                .contains("data-testid=\"reject-feedback\"").contains("Draft with AI");
        // An uploaded CV with no email address in it: the rejection email has nowhere to go.
        long noEmail = inRoundOne("no-email-later@example.com");
        jdbc.sql("UPDATE candidate SET email = NULL WHERE id = :id").param("id", noEmail).update();
        assertThat(draftFeedback.start(noEmail)).isEmpty();
    }

    @Test
    void undoingARejectIntoAHumanRoundSendsNoSecondNextRoundEmail() {
        long id = inRoundOne("undo-round2@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, kavya());
        moveStage.move(id, Stage.ROUND_2, Stage.REJECTED, "Panel said no", null);
        moveStage.move(id, Stage.REJECTED, Stage.ROUND_2, "Wrong candidate", kavya());

        assertThat(outbox.findByCandidate(id)).filteredOn(e -> e.kind() == EmailKind.NEXT_ROUND).hasSize(1);
        assertThat(outbox.findByCandidate(id)).filteredOn(e -> e.status() == EmailStatus.QUEUED)
                .extracting(EmailMessage::kind).doesNotContain(EmailKind.REJECTION, EmailKind.NEXT_ROUND);
    }

    @Test
    void aRejectSoonAfterAdvancingCancelsTheNextRoundEmail() {
        long id = inRoundOne("changed@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, kavya());
        moveStage.move(id, Stage.ROUND_2, Stage.REJECTED, "Panel said no", null);

        assertThat(only(id, EmailKind.NEXT_ROUND).status()).isEqualTo(EmailStatus.CANCELLED);
        assertThat(only(id, EmailKind.REJECTION).status()).isEqualTo(EmailStatus.QUEUED);
    }

    /** A failed stage email goes again only while the candidate is still in the stage it was for. */
    @Test
    void aFailedNextRoundEmailCannotBeSentAgainAfterTheCandidateMovedOn() {
        long id = inRoundOne("stale@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, kavya());
        EmailMessage nextRound = only(id, EmailKind.NEXT_ROUND);
        assertThat(nextRound.forStage()).isEqualTo(Stage.ROUND_2);
        fail(nextRound);
        moveStage.move(id, Stage.ROUND_2, Stage.REJECTED, "Panel said no", null);

        assertThatThrownBy(() -> retryEmail.retry(id, nextRound.id())).isInstanceOf(InvalidInputException.class)
                .hasMessage("Not sent again: this email was for round 2, and the candidate is now in rejected.");
        // The page's button too (the message shows after the redirect; this client keeps no session for it).
        http.postForObject("/candidates/" + id + "/emails/" + nextRound.id() + "/retry", null, String.class);
        assertThat(only(id, EmailKind.NEXT_ROUND).status()).isEqualTo(EmailStatus.FAILED);
    }

    @Test
    void aFailedStageEmailIsSentAgainWhileTheCandidateIsStillInThatStage() {
        long id = inRoundOne("still-there@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, kavya());
        EmailMessage nextRound = only(id, EmailKind.NEXT_ROUND);
        fail(nextRound);

        retryEmail.retry(id, nextRound.id());
        assertThat(only(id, EmailKind.NEXT_ROUND).status()).isEqualTo(EmailStatus.QUEUED);

        // Rejected after that: the move cancels the re-queued email, as for any unsent stage email.
        moveStage.move(id, Stage.ROUND_2, Stage.REJECTED, "Panel said no", null);
        assertThat(only(id, EmailKind.NEXT_ROUND).status()).isEqualTo(EmailStatus.CANCELLED);
    }

    /** Code review: a re-sent invite must not reach someone rejected meanwhile. */
    @Test
    void aReSentInviteIsCancelledByAReject() {
        long id = inRoundOne("invite-resent@example.com");
        EmailMessage invite = only(id, EmailKind.INTERVIEW_INVITE);
        fail(invite);
        retryEmail.retry(id, invite.id());
        assertThat(only(id, EmailKind.INTERVIEW_INVITE).status()).isEqualTo(EmailStatus.QUEUED);

        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "Not a fit", null);
        assertThat(only(id, EmailKind.INTERVIEW_INVITE).status()).isEqualTo(EmailStatus.CANCELLED);
    }

    /** Code review: an invite whose interview has closed would send a dead link. */
    @Test
    void anInviteForAClosedInterviewIsNotSentAgain() {
        long id = inRoundOne("invite-expired@example.com");
        EmailMessage invite = only(id, EmailKind.INTERVIEW_INVITE);
        fail(invite);
        jdbc.sql("UPDATE interview SET status = 'EXPIRED' WHERE candidate_id = :id").param("id", id).update();

        assertThatThrownBy(() -> retryEmail.retry(id, invite.id())).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("interview is no longer open");
        assertThat(only(id, EmailKind.INTERVIEW_INVITE).status()).isEqualTo(EmailStatus.FAILED);
    }

    /** Code review: reject, undo, reject again; the first, failed rejection must not go as a second one. */
    @Test
    void anOlderFailedRejectionIsNotSentAgainAfterANewerOne() {
        long id = inRoundOne("two-rejections@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "Not a fit", null);
        EmailMessage first = only(id, EmailKind.REJECTION);
        fail(first);
        moveStage.move(id, Stage.REJECTED, Stage.ROUND_1, "Wrong candidate", null);
        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "Not a fit after all", null);

        assertThatThrownBy(() -> retryEmail.retry(id, first.id())).isInstanceOf(InvalidInputException.class)
                .hasMessage("Not sent again: a newer email of this kind exists for this candidate.");
        assertThat(outbox.findByCandidate(id)).filteredOn(e -> e.id() == first.id())
                .singleElement().extracting(EmailMessage::status).isEqualTo(EmailStatus.FAILED);
    }

    @Test
    void theInviteIsForRoundOneAndAThankYouIsForNoStage() {
        long id = inRoundOne("invite-stage@example.com");
        assertThat(only(id, EmailKind.INTERVIEW_INVITE).forStage()).isEqualTo(Stage.ROUND_1);
        assertThat(EmailKind.THANK_YOU.isStageEmail()).isFalse();
    }

    @Test
    void onlyPeopleWhoKnowTheyAreInOurProcessGetARejection() {
        long goalId = goal();
        long uploaded = candidates.create(goalId, "Uploaded CV", "uploaded@example.com", "f", "text").id();
        long applied = candidates.create(goalId, "Applicant", "applied@example.com", "f", "text", CandidateSource.APPLIED).id();
        // The Reject form says so before the reject, and only for the one who gets nothing.
        assertThat(http.getForObject("/candidates/" + uploaded, String.class))
                .contains("No email goes to Uploaded CV: their CV was uploaded by the recruiter and they never heard from us.");
        assertThat(http.getForObject("/candidates/" + applied, String.class)).doesNotContain("No email goes to");
        for (long id : List.of(uploaded, applied)) {
            moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
            moveStage.move(id, Stage.SCREENED, Stage.REJECTED, "No B2B experience", null);
        }

        assertThat(outbox.findByCandidate(uploaded)).isEmpty(); // never applied, never heard from us
        // ...and the Emails record says why there is none.
        assertThat(http.getForObject("/candidates/" + uploaded, String.class)).contains("data-testid=\"no-rejection-email-record\"")
                .contains("No rejection email went to Uploaded CV");
        assertThat(http.getForObject("/candidates/" + applied, String.class)).doesNotContain("no-rejection-email-record");
        assertThat(only(applied, EmailKind.REJECTION).status()).isEqualTo(EmailStatus.QUEUED);
    }

    @Test
    void recruiterCanCancelAQueuedEmailFromTheCandidatePage() {
        long id = inRoundOne("cancel-page@example.com");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, kavya());
        EmailMessage email = only(id, EmailKind.NEXT_ROUND);
        long other = inRoundOne("other@example.com");

        // Another candidate's URL cannot cancel it.
        http.postForObject("/candidates/" + other + "/emails/" + email.id() + "/cancel", null, String.class);
        assertThat(only(id, EmailKind.NEXT_ROUND).status()).isEqualTo(EmailStatus.QUEUED);

        String page = http.postForObject("/candidates/" + id + "/emails/" + email.id() + "/cancel", null, String.class);
        assertThat(only(id, EmailKind.NEXT_ROUND).status()).isEqualTo(EmailStatus.CANCELLED);
        assertThat(page).contains("cancelled");
    }

    @Test
    void demoProfileSendsStageEmailsAfterFiveSecondsAndNeverToRealCandidates() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-demo.yml"));
        Properties demo = yaml.getObject();

        assertThat(demo.getProperty("hireline.mail.next-round-delay")).isEqualTo("5s");
        assertThat(demo.getProperty("hireline.mail.rejection-delay")).isEqualTo("5s");
        assertThat(demo.getProperty("hireline.mail.send-every")).isEqualTo("${MAIL_SEND_EVERY:5s}");
        assertThat(demo.getProperty("hireline.mail.allow-real-recipients")).isEqualTo("false");
    }

    // --- helpers ---

    private long goal() {
        long id = createGoal.create("Hire 5 SDRs, stage email test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(id, "Alex Recruiter");
        return id;
    }

    private long inRoundOne(String email) {
        long id = candidates.create(goal(), "Email Candidate", email, "f", "text").id();
        // The resume is read, as for anyone a recruiter screens (create alone starts no reading).
        jdbc.sql("UPDATE candidate SET ai_facts_status = 'DONE' WHERE id = :id").param("id", id).update();
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        return id;
    }

    private void fail(EmailMessage email) {
        jdbc.sql("UPDATE email_message SET status = 'FAILED', last_error = '550 test' WHERE id = :id")
                .param("id", email.id()).update();
    }

    private long kavya() {
        return interviewers.findActive().stream().filter(i -> i.name().equals("Kavya Menon")).findFirst().orElseThrow().id();
    }

    private EmailMessage only(long candidateId, EmailKind kind) {
        return outbox.findByCandidate(candidateId).stream().filter(e -> e.kind() == kind).reduce((a, b) -> {
            throw new AssertionError("more than one " + kind + " email");
        }).orElseThrow(() -> new AssertionError("no " + kind + " email"));
    }
}
