package com.hireline.core.port;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;

public interface EmailOutbox {

    /** Due after the delay, measured by the database clock: the same clock that decides what is due. */
    /** @param forStage the stage a stage email is for, or null (see {@link EmailKind#isStageEmail()}) */
    EmailMessage queue(long candidateId, EmailKind kind, Stage forStage, String toAddress, String subject, String body,
                       String html,
                       Duration delay);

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

    /**
     * "Send now": a QUEUED email that has not been tried yet becomes due at once (by the database clock); the sender
     * takes it on its next run, through its usual checks. False if it was sent, cancelled, already tried or gone.
     */
    boolean sendNow(long id);

    /** Cancels this candidate's emails of these kinds that have not gone yet. Returns how many. */
    int cancelQueued(long candidateId, Collection<EmailKind> kinds);

    /** FAILED → QUEUED with fresh attempts, due now. False unless the email is this candidate's and FAILED. */
    /**
     * Queues a FAILED email again. With {@code candidateStillIn}, only if the candidate is in that stage
     * (checked under a lock on the candidate row, so a stage move cannot slip in between) and no newer email
     * of the same kind exists for them.
     */
    boolean requeueFailed(long candidateId, long emailId, Stage candidateStillIn);

    /** Newest first. */
    List<EmailMessage> findByCandidate(long candidateId);
}
