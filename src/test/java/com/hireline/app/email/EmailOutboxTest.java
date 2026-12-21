package com.hireline.app.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.HireLineIntegrationTest;
import com.hireline.RecordingEmailSender;
import com.hireline.app.goal.CreateGoal;
import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailStatus;
import com.hireline.core.email.OutgoingEmail;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.EmailOutbox;

/** The outbox: delay, cancel, retry, redirect, and the candidate page. */
@HireLineIntegrationTest
class EmailOutboxTest {

    @Autowired QueueEmail queueEmail;
    @Autowired SendDueEmails sendDueEmails;
    @Autowired EmailOutbox outbox;
    @Autowired RecordingEmailSender sender;
    @Autowired CreateGoal createGoal;
    @Autowired CandidateRepository candidates;
    @Autowired JdbcClient jdbc;
    @Autowired TestRestTemplate http;

    /**
     * The test database is shared: other tests leave invite and thank-you emails queued (the scheduled
     * sender is off in tests). One send run handles at most 20, so leftovers could crowd out this test's email.
     */
    @BeforeEach
    void cancelOtherTestsQueuedEmails() {
        jdbc.sql("UPDATE email_message SET status = 'CANCELLED' WHERE status = 'QUEUED'").update();
    }

    @Test
    void dueEmailIsSentOnceAndLaterOneWaits() {
        long candidate = candidate("due@example.com");
        EmailMessage now = queue(candidate, "due@example.com", Duration.ZERO);
        EmailMessage later = queue(candidate, "due@example.com", Duration.ofHours(48));

        sendDueEmails.sendDue();
        sendDueEmails.sendDue(); // nothing sent twice

        assertThat(sender.sentTo("due@example.com")).hasSize(1);
        assertThat(sender.sentTo("due@example.com").getFirst().subject()).isEqualTo("Thanks for applying: AE");
        assertThat(status(now)).isEqualTo(EmailStatus.SENT);
        assertThat(status(later)).isEqualTo(EmailStatus.QUEUED);
        assertThat(outbox.findByCandidate(candidate).stream().filter(e -> e.id() == now.id()).findFirst().orElseThrow()
                .deliveredTo()).isEqualTo("due@example.com");
    }

    @Test
    void cancelledEmailIsNeverSent() {
        long candidate = candidate("cancel@example.com");
        EmailMessage email = queue(candidate, "cancel@example.com", Duration.ZERO);

        assertThat(outbox.cancel(email.id())).isTrue();
        sendDueEmails.sendDue();

        assertThat(sender.sentTo("cancel@example.com")).isEmpty();
        assertThat(outbox.cancel(email.id())).isFalse(); // only a queued email can be cancelled
    }

    /** "Send now" makes a waiting rejection due at once; it is not offered for other kinds (a thank-you, a reminder). */
    @Test
    void sendNowMakesAWaitingStageEmailDue() {
        long candidate = candidate("sendnow@example.com");
        EmailMessage rejection = queueEmail.queue(candidate, "sendnow@example.com", EmailKind.REJECTION,
                com.hireline.core.candidate.Stage.REJECTED,
                Map.of("name", "Asha", "role", "AE", "feedback", "", "deleteLink", "http://localhost/privacy/x"),
                Duration.ofHours(24)).orElseThrow();
        EmailMessage thanks = queue(candidate, "sendnow@example.com", Duration.ofHours(24));
        assertThat(SendEmailNow.offered(rejection)).isTrue();
        assertThat(SendEmailNow.offered(thanks)).isFalse();
        assertThat(http.getForObject("/candidates/" + candidate, String.class)).contains("data-testid=\"send-now\"");

        http.postForObject("/candidates/" + candidate + "/emails/" + thanks.id() + "/send-now", null, String.class);
        http.postForObject("/candidates/" + candidate + "/emails/" + rejection.id() + "/send-now", null, String.class);
        sendDueEmails.sendDue();

        assertThat(status(rejection)).isEqualTo(EmailStatus.SENT);
        assertThat(status(thanks)).isEqualTo(EmailStatus.QUEUED); // not offered, so the route leaves it waiting
        assertThat(outbox.sendNow(rejection.id())).isFalse(); // sent: nothing to hurry
    }

    @Test
    void failedSendIsRetriedThenGivenUp() {
        long candidate = candidate("flaky@example.com");
        EmailMessage email = queue(candidate, "flaky@example.com", Duration.ZERO);

        sender.failNext("flaky@example.com", 1);
        sendDueEmails.sendDue();
        EmailMessage afterOne = find(email);
        assertThat(afterOne.status()).isEqualTo(EmailStatus.QUEUED);
        assertThat(afterOne.sendAfter()).isBetween(Instant.now().plusSeconds(50), Instant.now().plusSeconds(70)); // 1m

        for (int attempt = 2; attempt <= sendDueEmails.maxAttempts(); attempt++) {
            sender.failNext("flaky@example.com", 1);
            makeDue(email);
            sendDueEmails.sendDue();
        }

        EmailMessage after = find(email);
        assertThat(after.status()).isEqualTo(EmailStatus.FAILED);
        assertThat(after.attempts()).isEqualTo(9); // first try + 8 retries over about two days
        assertThat(after.lastError()).isEqualTo("Mail server said no");
        assertThat(sender.sentTo("flaky@example.com")).isEmpty();

        // The recruiter sends it again once the problem is fixed.
        assertThat(http.postForObject("/candidates/" + candidate + "/emails/" + email.id() + "/retry", null, String.class))
                .contains("id=\"emails\"");
        sendDueEmails.sendDue();
        assertThat(find(email).status()).isEqualTo(EmailStatus.SENT);
    }

    @Test
    void outageStopsTheRunAndOnlyTheTriedEmailUsesAnAttempt() {
        long candidate = candidate("outage1@example.com");
        EmailMessage first = queue(candidate, "outage1@example.com", Duration.ZERO);
        EmailMessage second = queue(candidate, "outage2@example.com", Duration.ZERO);
        EmailMessage third = queue(candidate, "outage3@example.com", Duration.ZERO);
        sendDueEmails.sendDue(); // send whatever other tests left due, so this run starts clean
        first = find(first);
        assertThat(first.status()).isEqualTo(EmailStatus.SENT);
        EmailMessage fourth = queue(candidate, "outage4@example.com", Duration.ZERO);
        EmailMessage fifth = queue(candidate, "outage5@example.com", Duration.ZERO);

        sender.serverDown(true);
        try {
            assertThat(sendDueEmails.sendDue()).isEqualTo(1);
        } finally {
            sender.serverDown(false);
        }

        assertThat(find(fourth).attempts() + find(fifth).attempts()).isEqualTo(1);
        assertThat(find(fourth).status()).isEqualTo(EmailStatus.QUEUED);
        assertThat(find(fifth).status()).isEqualTo(EmailStatus.QUEUED);
        assertThat(Arrays.asList(find(fourth).lastError(), find(fifth).lastError())).contains("Connection refused");

        // Server back: the untouched one goes now, the tried one at its next retry.
        sendDueEmails.sendDue();
        makeDue(fourth);
        makeDue(fifth);
        sendDueEmails.sendDue();
        assertThat(find(fourth).status()).isEqualTo(EmailStatus.SENT);
        assertThat(find(fifth).status()).isEqualTo(EmailStatus.SENT);
        assertThat(find(second).status()).isEqualTo(EmailStatus.SENT);
        assertThat(find(third).status()).isEqualTo(EmailStatus.SENT);
    }

    @Test
    void refusedAddressFailsAtOnce() {
        long candidate = candidate("nobody@example.com");
        sender.refuse("nobody@example.com");
        EmailMessage email = queue(candidate, "nobody@example.com", Duration.ZERO);

        sendDueEmails.sendDue();

        assertThat(find(email).status()).isEqualTo(EmailStatus.FAILED);
        assertThat(find(email).attempts()).isEqualTo(1);
        assertThat(find(email).lastError()).isEqualTo("550 No such user");
    }

    @Test
    void redirectSendsToOneAddressWithATagPerCandidateAndSaysWhoItWasFor() {
        MailRouting routing = new MailRouting("HireLine <jobs@hireline.local>", "me@example.com", false);
        EmailMessage message = new EmailMessage(1, 21, EmailKind.THANK_YOU, "asha@example.com", "Thanks", "Hi Asha", null,
                EmailStatus.QUEUED, Instant.now(), 0, null, null, null, null);

        OutgoingEmail routed = routing.route(message);

        assertThat(routed.to()).isEqualTo("me+c21@example.com");
        assertThat(MailRouting.tagged("me+hireline@example.com", 21)).isEqualTo("me+hireline-c21@example.com");
        assertThat(routed.subject()).isEqualTo("[to: asha@example.com] Thanks");
        assertThat(routed.body()).startsWith("In production this email would go to asha@example.com.").endsWith("Hi Asha");
    }

    @Test
    void candidateWithoutEmailGetsNothingQueued() {
        long candidate = candidate(null);
        assertThat(queueEmail.queue(candidate, null, EmailKind.THANK_YOU, null, values(), Duration.ZERO)).isEmpty();
    }

    @Test
    void candidatePageListsEmails() {
        long candidate = candidate("page@example.com");
        queue(candidate, "page@example.com", Duration.ofHours(1));

        assertThat(http.getForObject("/candidates/" + candidate, String.class))
                .contains("id=\"emails\"").contains("Thanks for applying: AE").contains("queued");
    }

    private long candidate(String email) {
        long goal = createGoal.create("Hire 2 AEs for email tests").id();
        return candidates.create(goal, "Test Candidate", email, "f", "text").id();
    }

    private EmailMessage queue(long candidate, String to, Duration delay) {
        return queueEmail.queue(candidate, to, EmailKind.THANK_YOU, null, values(), delay).orElseThrow();
    }

    private static Map<String, String> values() {
        return Map.of("name", "Asha", "role", "AE", "deleteLink", "http://localhost/privacy/x");
    }

    private EmailMessage find(EmailMessage email) {
        return outbox.findByCandidate(email.candidateId()).stream().filter(e -> e.id() == email.id()).findFirst().orElseThrow();
    }

    private EmailStatus status(EmailMessage email) {
        return find(email).status();
    }

    private void makeDue(EmailMessage email) {
        jdbc.sql("UPDATE email_message SET send_after = now() WHERE id = :id").param("id", email.id()).update();
    }
}
