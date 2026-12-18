package com.hireline.app.email;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.OutgoingEmail;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.EmailSender;

/**
 * Background sender (design rule 11). Each email is locked, sent and marked in one transaction,
 * with SKIP LOCKED, so two app instances never send the same email. If the app dies after the mail
 * server accepted an email but before the commit, that email is sent again: at least once, never lost.
 */
@Service
public class SendDueEmails {

    static final int MAX_ATTEMPTS = 3;
    static final int BATCH = 20;

    private static final Logger log = LoggerFactory.getLogger(SendDueEmails.class);

    private final EmailOutbox outbox;
    private final EmailSender sender;
    private final MailRouting routing;
    private final TransactionTemplate tx;

    public SendDueEmails(EmailOutbox outbox, EmailSender sender, MailRouting routing, TransactionTemplate tx) {
        this.outbox = outbox;
        this.sender = sender;
        this.routing = routing;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${hireline.mail.send-every:30s}")
    public void onSchedule() {
        sendDue();
    }

    /** @return how many emails were handled (sent or failed) */
    public int sendDue() {
        int handled = 0;
        while (handled < BATCH && Boolean.TRUE.equals(tx.execute(status -> sendNext()))) {
            handled++;
        }
        return handled;
    }

    private boolean sendNext() {
        Optional<EmailMessage> next = outbox.lockNextDue();
        if (next.isEmpty()) {
            return false;
        }
        EmailMessage message = next.get();
        OutgoingEmail email = routing.route(message);
        try {
            sender.send(email);
            outbox.markSent(message.id(), email.to());
        } catch (RuntimeException e) {
            int attempts = message.attempts() + 1;
            // Wait 1, then 2 minutes between attempts; give up after MAX_ATTEMPTS.
            Instant retryAt = attempts >= MAX_ATTEMPTS ? null : Instant.now().plus(Duration.ofMinutes(attempts));
            log.warn("Email {} attempt {} failed: {}", message.id(), attempts, e.getMessage());
            outbox.markAttemptFailed(message.id(), e.getMessage(), retryAt);
        }
        return true;
    }
}
