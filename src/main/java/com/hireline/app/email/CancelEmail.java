package com.hireline.app.email;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.port.EmailOutbox;

/**
 * The recruiter stops an email that has not gone yet. Cancelling an unsent next-round email also cancels the
 * reminders to book that came with it: without the next-round email the candidate never got the link.
 */
@Service
public class CancelEmail {

    private final EmailOutbox outbox;

    public CancelEmail(EmailOutbox outbox) {
        this.outbox = outbox;
    }

    /** Only this candidate's own emails; does nothing if it went meanwhile (the page shows the current status). */
    @Transactional
    public void cancel(long candidateId, long emailId) {
        EmailMessage email = outbox.findByCandidate(candidateId).stream().filter(e -> e.id() == emailId).findFirst()
                .orElse(null);
        if (email == null || !outbox.cancel(emailId)) {
            return;
        }
        if (email.kind() == EmailKind.NEXT_ROUND) {
            outbox.cancelQueued(candidateId, List.of(EmailKind.BOOKING_REMINDER));
        }
    }
}
