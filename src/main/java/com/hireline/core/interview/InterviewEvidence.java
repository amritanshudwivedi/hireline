package com.hireline.core.interview;

import com.hireline.core.resume.QuoteCheck;

/**
 * Whether the AI's quote backs its score. Any quote must be found in the candidate's own messages.
 * A score of 2 or more also needs a quote of at least 4 words: "yes, sure" proves nothing.
 */
public final class InterviewEvidence {

    public static final int MIN_WORDS = 4;

    private InterviewEvidence() {
    }

    public static boolean isVerified(int score, String quote, String candidateText) {
        if (quote == null || quote.isBlank()) {
            return false;
        }
        if (score >= 2 && words(quote) < MIN_WORDS) {
            return false;
        }
        return QuoteCheck.isInResume(quote, candidateText);
    }

    static int words(String text) {
        return text.strip().split("\\s+").length;
    }
}
