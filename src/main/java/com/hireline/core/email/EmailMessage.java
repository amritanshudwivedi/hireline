package com.hireline.core.email;

import java.time.Instant;

import com.hireline.core.candidate.Stage;

/** A row of the outbox. toAddress is the candidate; deliveredTo is where it really went (null until sent). */
public record EmailMessage(
        long id,
        long candidateId,
        EmailKind kind,
        String toAddress,
        String subject,
        String body,
        String html,
        EmailStatus status,
        Instant sendAfter,
        int attempts,
        String lastError,
        String deliveredTo,
        Instant sentAt,
        Stage forStage) {
}
