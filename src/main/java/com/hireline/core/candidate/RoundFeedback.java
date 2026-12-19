package com.hireline.core.candidate;

import java.time.Instant;

/**
 * Interviewer feedback on a human round, entered by the recruiter for the interviewer. Internal: never shown to
 * the candidate. Add-only; the newest for a round is the current one.
 */
public record RoundFeedback(long id, long candidateId, Stage forStage, Long interviewerId, String feedback,
                            Instant createdAt) {

    public static final int MAX_LENGTH = 4000;
}
