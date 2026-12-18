package com.hireline.app.email;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailRejectedException;
import com.hireline.core.email.EmailServerUnavailableException;
import com.hireline.core.email.OutgoingEmail;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.EmailSender;

/**
 * Background sender (design rule 11). Each email is locked, sent and marked in one transaction,
 * with SKIP LOCKED, so two app instances never send the same email. If the app dies after the mail
 * server accepted an email but before the commit, that email is sent again: at least once, never lost.
 *
 * <p>Failures:
 * <ul>
 *   <li>Server unavailable: this email waits for its next retry and the run stops, so an outage
 *       does not use up an attempt of every queued email.</li>
 *   <li>Recipient refused: FAILED at once; retrying will not help.</li>
 *   <li>Anything else: this email waits for its next retry; the run goes on.</li>
 * </ul>
 * Retries follow hireline.mail.retry-delays (about two days in all); after the last one, FAILED.
 */
@Service
public class SendDueEmails {

    static final int BATCH = 20;

    private static final Logger log = LoggerFactory.getLogger(SendDueEmails.class);

    private enum Outcome { NOTHING_DUE, HANDLED, STOP }

    private final EmailOutbox outbox;
    private final EmailSender sender;
    private final MailRouting routing;
    private final TransactionTemplate tx;
    private final List<Duration> retryDelays;

    public SendDueEmails(EmailOutbox outbox, EmailSender sender, MailRouting routing, TransactionTemplate tx,
                         @Value("${hireline.mail.retry-delays}") List<Duration> retryDelays) {
        this.outbox = outbox;
        this.sender = sender;
        this.routing = routing;
        this.tx = tx;
        this.retryDelays = List.copyOf(retryDelays);
    }

    @Scheduled(fixedDelayString = "${hireline.mail.send-every:30s}")
    public void onSchedule() {
        sendDue();
    }

    /** @return how many emails were handled (sent or failed) in this run */
    public int sendDue() {
        int handled = 0;
        while (handled < BATCH) {
            Outcome outcome = tx.execute(status -> sendNext());
            if (outcome == Outcome.NOTHING_DUE) {
                break;
            }
            handled++;
            if (outcome == Outcome.STOP) {
                break;
            }
        }
        return handled;
    }

    /** First try plus one per retry delay. */
    public int maxAttempts() {
        return retryDelays.size() + 1;
    }

    /** How long to wait after this many failed attempts, or null when it is time to give up. */
    Duration retryIn(int failedAttempts) {
        return failedAttempts > retryDelays.size() ? null : retryDelays.get(failedAttempts - 1);
    }

    private Outcome sendNext() {
        Optional<EmailMessage> next = outbox.lockNextDue();
        if (next.isEmpty()) {
            return Outcome.NOTHING_DUE;
        }
        EmailMessage message = next.get();
        OutgoingEmail email = routing.route(message);
        int attempts = message.attempts() + 1;
        try {
            sender.send(email);
            outbox.markSent(message.id(), email.to());
            return Outcome.HANDLED;
        } catch (EmailRejectedException e) {
            log.warn("Email {} refused by the mail server: {}", message.id(), e.getMessage());
            outbox.markAttemptFailed(message.id(), e.getMessage(), null);
            return Outcome.HANDLED;
        } catch (EmailServerUnavailableException e) {
            log.warn("Mail server unavailable (email {}, attempt {}); stopping this run: {}",
                    message.id(), attempts, e.getMessage());
            outbox.markAttemptFailed(message.id(), e.getMessage(), retryIn(attempts));
            return Outcome.STOP;
        } catch (RuntimeException e) {
            log.warn("Email {} attempt {} failed: {}", message.id(), attempts, e.getMessage());
            outbox.markAttemptFailed(message.id(), e.getMessage(), retryIn(attempts));
            return Outcome.HANDLED;
        }
    }
}
