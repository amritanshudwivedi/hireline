package com.hireline.app.candidate;

import static org.assertj.core.api.Assertions.assertThat;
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

import com.hireline.HireLineIntegrationTest;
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

    @Test
    void onlyPeopleWhoKnowTheyAreInOurProcessGetARejection() {
        long goalId = goal();
        long uploaded = candidates.create(goalId, "Uploaded CV", "uploaded@example.com", "f", "text").id();
        long applied = candidates.create(goalId, "Applicant", "applied@example.com", "f", "text", CandidateSource.APPLIED).id();
        for (long id : List.of(uploaded, applied)) {
            moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
            moveStage.move(id, Stage.SCREENED, Stage.REJECTED, "No B2B experience", null);
        }

        assertThat(outbox.findByCandidate(uploaded)).isEmpty(); // never applied, never heard from us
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
    void demoProfileSendsStageEmailsAfterThirtySecondsAndNeverToRealCandidates() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-demo.yml"));
        Properties demo = yaml.getObject();

        assertThat(demo.getProperty("hireline.mail.next-round-delay")).isEqualTo("30s");
        assertThat(demo.getProperty("hireline.mail.rejection-delay")).isEqualTo("30s");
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
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        return id;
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
