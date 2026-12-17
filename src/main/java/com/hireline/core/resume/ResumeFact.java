package com.hireline.core.resume;

/**
 * What the AI read from a resume for one criterion, with the quote that proves it.
 *
 * @param quoteVerified code found evidenceQuote in the resume text; if false the claim is not trusted
 */
public record ResumeFact(
        String criterion,
        Match match,
        String value,
        String evidenceQuote,
        boolean quoteVerified,
        String promptVersion,
        String model) {

    /** A YES or PARTIAL only counts when its quote was found in the resume. */
    public boolean isTrusted() {
        return match == Match.NO || quoteVerified;
    }
}
