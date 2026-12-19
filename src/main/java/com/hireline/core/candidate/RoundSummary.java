package com.hireline.core.candidate;

import java.util.List;

/**
 * The AI's summary of an interviewer's transcript: what happened, with quotes. Each quote is checked against the
 * transcript by code. It never carries a verdict: that is the interviewer's.
 *
 * @param flagged the transcript holds text that reads like an instruction to the AI (it may be the candidate's own
 *                words): shown to the recruiter, never refused
 */
public record RoundSummary(String summary, List<Point> strengths, List<Point> concerns, boolean flagged) {

    public RoundSummary {
        strengths = strengths == null ? List.of() : List.copyOf(strengths);
        concerns = concerns == null ? List.of() : List.copyOf(concerns);
    }

    public record Point(String point, String quote, boolean quoteVerified) {
    }
}
