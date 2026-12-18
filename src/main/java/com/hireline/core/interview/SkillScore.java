package com.hireline.core.interview;

import com.hireline.core.profile.Importance;

/**
 * The AI's rating of one skill, with the proof. quoteVerified is set by code: a score of 2 or more
 * needs a quote found in the candidate's own messages, or it is not counted. A 1 with no quote means
 * "not shown": absence needs no quote, so it counts.
 */
public record SkillScore(String skill, Importance importance, int score, String quote, String reason,
                         boolean quoteVerified) {

    /** The score that counts, or null when the evidence was not found. */
    public Integer countedScore() {
        return quoteVerified || notShown() ? score : null;
    }

    /** The AI says the skill did not come up at all. */
    public boolean notShown() {
        return score == 1 && (quote == null || quote.isBlank());
    }
}
