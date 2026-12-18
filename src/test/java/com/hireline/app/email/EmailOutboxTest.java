package com.hireline.app.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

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

    @Test
    void failedSendIsRetriedThenGivenUp() {
        long candidate = candidate("flaky@example.com");
        EmailMessage email = queue(candidate, "flaky@example.com", Duration.ZERO);

        for (int attempt = 1; attempt <= SendDueEmails.MAX_ATTEMPTS; attempt++) {
            sender.failNext("flaky@example.com", 1);
            makeDue(email);
            sendDueEmails.sendDue();
        }

        EmailMessage after = find(email);
        assertThat(after.status()).isEqualTo(EmailStatus.FAILED);
        assertThat(after.attempts()).isEqualTo(3);
        assertThat(after.lastError()).isEqualTo("Mail server said no");
        assertThat(sender.sentTo("flaky@example.com")).isEmpty();
    }

    @Test
    void redirectSendsToOneAddressAndSaysWhoItWasFor() {
        MailRouting routing = new MailRouting("HireLine <jobs@hireline.local>", "me@example.com", false);
        EmailMessage message = new EmailMessage(1, 1, EmailKind.THANK_YOU, "asha@example.com", "Thanks", "Hi Asha",
                EmailStatus.QUEUED, Instant.now(), 0, null, null, null);

        OutgoingEmail routed = routing.route(message);

        assertThat(routed.to()).isEqualTo("me@example.com");
        assertThat(routed.subject()).isEqualTo("[to: asha@example.com] Thanks");
        assertThat(routed.body()).startsWith("In production this email would go to asha@example.com.").endsWith("Hi Asha");
    }

    @Test
    void candidateWithoutEmailGetsNothingQueued() {
        long candidate = candidate(null);
        assertThat(queueEmail.queue(candidate, null, EmailKind.THANK_YOU, values(), Duration.ZERO)).isEmpty();
    }

    @Test
    void candidatePageListsEmails() {
        long candidate = candidate("page@example.com");
        queue(candidate, "page@example.com", Duration.ofHours(1));

        assertThat(http.getForObject("/candidates/" + candidate, String.class))
                .contains("<h2>Emails</h2>").contains("Thanks for applying: AE").contains("queued");
    }

    private long candidate(String email) {
        long goal = createGoal.create("Hire 2 AEs for email tests").id();
        return candidates.create(goal, "Test Candidate", email, "f", "text").id();
    }

    private EmailMessage queue(long candidate, String to, Duration delay) {
        return queueEmail.queue(candidate, to, EmailKind.THANK_YOU, values(), delay).orElseThrow();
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
