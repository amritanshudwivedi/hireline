package com.hireline.core.interview;

import com.hireline.core.profile.Importance;

/**
 * A skill the AI interview tests, from the interview spec.
 *
 * @param testedIn      the part of the call that tests it: the skill is reached once the candidate has answered
 *                      a line from that part. Null means every part tests it (always reached).
 * @param fromCriterion the role-profile criterion this skill comes from; null in the built-in default spec
 */
public record Skill(String name, Importance importance, String description, InterviewStage testedIn,
                    String fromCriterion) {
}
