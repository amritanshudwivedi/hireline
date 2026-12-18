package com.hireline.core.interview;

import com.hireline.core.profile.Importance;

/**
 * The AI's rating of one skill, with the proof. Code sets the two flags:
 * <ul>
 *   <li>quoteVerified: see {@link InterviewEvidence}. An unverified score is not counted. A 1 with no quote
 *       means "not shown": absence needs no quote, so it counts.</li>
 *   <li>notReached: a time or turn limit ended the call before this skill was tested. No score
 *       (score is null): it can neither reject nor advance the candidate.</li>
 * </ul>
 */
public record SkillScore(String skill, Importance importance, Integer score, String quote, String reason,
                         boolean quoteVerified, boolean notReached) {

    public static SkillScore rated(Skill skill, int score, String quote, String reason, boolean quoteVerified) {
        return new SkillScore(skill.name(), skill.importance(), score, quote, reason, quoteVerified, false);
    }

    public static SkillScore notReached(Skill skill, EndedBy endedBy) {
        String why = endedBy == EndedBy.TIME_LIMIT ? "time ran out" : "the message limit was reached";
        return new SkillScore(skill.name(), skill.importance(), null, "", "Not reached: " + why + " first.", false, true);
    }

    /** The score that counts, or null when it was not reached or the evidence was not found. */
    public Integer countedScore() {
        if (notReached) {
            return null;
        }
        return quoteVerified || notShown() ? score : null;
    }

    /** The AI says the skill did not come up at all. */
    public boolean notShown() {
        return !notReached && score != null && score == 1 && (quote == null || quote.isBlank());
    }
}
