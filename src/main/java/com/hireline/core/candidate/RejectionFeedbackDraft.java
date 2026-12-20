package com.hireline.core.candidate;

import java.time.Instant;

/** The AI's draft of a candidate's rejection feedback (table rejection_feedback_draft): only shown to the recruiter. */
public record RejectionFeedbackDraft(long candidateId, Status status, String draft, String inputHash, String error,
                                     String promptVersion, String model, Instant createdAt) {

    public enum Status { DRAFTING, DONE, FAILED }
}
