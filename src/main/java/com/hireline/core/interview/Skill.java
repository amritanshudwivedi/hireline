package com.hireline.core.interview;

import com.hireline.core.profile.Importance;

/**
 * A skill the role-play tests, from the rubric file.
 *
 * @param testedIn the part of the call that tests it: the skill is reached once the candidate has answered
 *                 a buyer line from that part. Null means every part tests it (always reached).
 */
public record Skill(String name, Importance importance, String description, InterviewStage testedIn) {
}
