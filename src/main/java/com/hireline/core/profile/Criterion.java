package com.hireline.core.profile;

import java.util.Objects;

/**
 * One screening criterion of a role profile.
 * Values are only tidied here; {@link ProfileRules} decides whether they are acceptable.
 *
 * @param weight how much it counts, 1 to 10
 * @param reason why it matters for the goal (shown to the recruiter)
 */
public record Criterion(String name, Importance importance, int weight, String reason) {

    public Criterion {
        Objects.requireNonNull(importance, "importance");
        name = name == null ? "" : name.strip();
        reason = reason == null ? "" : reason.strip();
    }
}
