package com.hireline.core.candidate;

import java.time.Instant;

/**
 * Feedback on a human round: from the interviewer's own page (their verdict, notes, and an optional transcript the
 * AI summarizes), or typed in by the recruiter for them. Internal: never shown to the candidate. Add-only; the
 * newest for a round is the current one.
 *
 * @param feedback      the notes (optional from the interviewer; required when the recruiter types it)
 * @param verdict       the interviewer's; null on feedback the recruiter typed
 * @param summaryStatus null when there is no transcript to summarize
 */
public record RoundFeedback(long id, long candidateId, Stage forStage, Long interviewerId, String feedback,
                            Instant createdAt, Source source, HireVerdict verdict, String transcript,
                            SummaryStatus summaryStatus, RoundSummary summary, String promptVersion, String model) {

    public static final int MAX_LENGTH = 4000;
    public static final int MAX_TRANSCRIPT = 20_000;

    public enum Source { RECRUITER, INTERVIEWER }

    public enum SummaryStatus { SUMMARIZING, DONE, FAILED }
}
