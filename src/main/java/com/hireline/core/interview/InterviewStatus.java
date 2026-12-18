package com.hireline.core.interview;

/** The chat's life. Scoring has its own status (ScoringStatus), like the AI reading of a resume. */
public enum InterviewStatus {
    /** Invited; the link has not been used yet. */
    PENDING,
    IN_PROGRESS,
    /** The chat ended (turn or time limit, or the candidate finished); scoring follows. */
    COMPLETED,
    /** The link ran out before the candidate answered anything. */
    EXPIRED
}
