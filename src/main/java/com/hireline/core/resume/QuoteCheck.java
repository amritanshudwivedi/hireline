package com.hireline.core.resume;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Guards against made-up evidence: a quote only counts if it really appears in the resume.
 * Comparison ignores case, punctuation, bullets, curly quotes and line breaks, since PDF text
 * extraction and the model both reshuffle those.
 */
public final class QuoteCheck {

    private QuoteCheck() {
    }

    public static boolean isInResume(String quote, String resumeText) {
        if (quote == null || resumeText == null) {
            return false;
        }
        String q = normalize(quote);
        return !q.isEmpty() && normalize(resumeText).contains(q);
    }

    static String normalize(String text) {
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return folded.replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
