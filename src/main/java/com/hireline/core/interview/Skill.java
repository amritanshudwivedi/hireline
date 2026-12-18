package com.hireline.core.interview;

import com.hireline.core.profile.Importance;

/** A skill the role-play tests, from the rubric file. */
public record Skill(String name, Importance importance, String description) {
}
