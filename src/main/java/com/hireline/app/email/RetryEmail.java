package com.hireline.app.email;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.port.EmailOutbox;

/** The recruiter sends a FAILED email again, e.g. after fixing the mail settings. */
@Service
public class RetryEmail {

    private final EmailOutbox outbox;

    public RetryEmail(EmailOutbox outbox) {
        this.outbox = outbox;
    }

    public void retry(long candidateId, long emailId) {
        if (!outbox.requeueFailed(candidateId, emailId)) {
            throw new InvalidInputException("Only a failed email can be sent again.");
        }
    }
}
