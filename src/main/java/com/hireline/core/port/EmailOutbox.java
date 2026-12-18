package com.hireline.core.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;

public interface EmailOutbox {

    EmailMessage queue(long candidateId, EmailKind kind, String toAddress, String subject, String body, Instant sendAfter);

    /**
     * Locks the next due QUEUED email until the surrounding transaction ends; other senders skip it.
     * Call inside a transaction.
     */
    Optional<EmailMessage> lockNextDue();

    void markSent(long id, String deliveredTo);

    /** One more failed attempt: retry at retryAt, or FAILED for good when retryAt is null. */
    void markAttemptFailed(long id, String error, Instant retryAt);

    /** Only a QUEUED email can be cancelled. Returns false if it was already sent or gone. */
    boolean cancel(long id);

    /** Newest first. */
    List<EmailMessage> findByCandidate(long candidateId);
}
