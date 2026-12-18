package com.hireline.core.port;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;

public interface EmailOutbox {

    /** Due after the delay, measured by the database clock: the same clock that decides what is due. */
    EmailMessage queue(long candidateId, EmailKind kind, String toAddress, String subject, String body, Duration delay);

    /**
     * Locks the next due QUEUED email until the surrounding transaction ends; other senders skip it.
     * Call inside a transaction.
     */
    Optional<EmailMessage> lockNextDue();

    void markSent(long id, String deliveredTo);

    /** One more failed attempt: retry after retryIn, or FAILED for good when retryIn is null. */
    void markAttemptFailed(long id, String error, Duration retryIn);

    /** Only a QUEUED email can be cancelled. Returns false if it was already sent or gone. */
    boolean cancel(long id);

    /** Cancels this candidate's emails of these kinds that have not gone yet. Returns how many. */
    int cancelQueued(long candidateId, Collection<EmailKind> kinds);

    /** FAILED → QUEUED with fresh attempts, due now. False unless the email is this candidate's and FAILED. */
    boolean requeueFailed(long candidateId, long emailId);

    /** Newest first. */
    List<EmailMessage> findByCandidate(long candidateId);
}
