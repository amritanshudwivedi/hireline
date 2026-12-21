package com.hireline.app.email;

import java.util.Set;

import org.springframework.stereotype.Service;

import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailStatus;
import com.hireline.core.port.EmailOutbox;

/**
 * "Send now" on a stage email that waits out its delay (next round: 15 min; rejection: 24 h). The delay is there so
 * the recruiter can cancel; once they are sure, they need not wait. It only moves the send time: the sender still
 * sends it, and a stage move before then still cancels it. Not for a booking reminder (it is meant for a later day)
 * or an email being retried (it waits because the mail server failed).
 */
@Service
public class SendEmailNow {

    static final Set<EmailKind> KINDS = Set.of(EmailKind.NEXT_ROUND, EmailKind.REJECTION, EmailKind.OFFER);

    private final EmailOutbox outbox;

    public SendEmailNow(EmailOutbox outbox) {
        this.outbox = outbox;
    }

    /** Whether the page offers "Send now" for this email. */
    public static boolean offered(EmailMessage email) {
        return KINDS.contains(email.kind()) && email.status() == EmailStatus.QUEUED && email.attempts() == 0;
    }

    /** Only this candidate's own emails; does nothing if it went or was cancelled meanwhile (the page shows the status). */
    public void sendNow(long candidateId, long emailId) {
        outbox.findByCandidate(candidateId).stream()
                .filter(e -> e.id() == emailId && offered(e))
                .findFirst()
                .ifPresent(e -> outbox.sendNow(emailId));
    }
}
