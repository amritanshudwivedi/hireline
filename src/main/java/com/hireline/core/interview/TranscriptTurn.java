package com.hireline.core.interview;

import java.time.Instant;

/**
 * One message of the role-play.
 *
 * @param stage    for buyer lines, the stage code asked for
 * @param fallback      true if the AI's reply was unusable and the scripted line was used
 * @param promptVersion for an AI-written buyer line, the prompt and model behind it (design rule 7)
 */
public record TranscriptTurn(Speaker speaker, String text, InterviewStage stage, boolean fallback, Instant at,
                             String promptVersion, String model) {

    public static TranscriptTurn candidate(String text, Instant at) {
        return new TranscriptTurn(Speaker.CANDIDATE, text, null, false, at, null, null);
    }

    /** A line code wrote: the scripted opening, or a fallback when the AI's reply was unusable. */
    public static TranscriptTurn scriptedBuyer(String text, InterviewStage stage, boolean fallback, Instant at) {
        return new TranscriptTurn(Speaker.BUYER, text, stage, fallback, at, null, null);
    }

    public enum Speaker { CANDIDATE, BUYER }
}
