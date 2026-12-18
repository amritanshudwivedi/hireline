package com.hireline.core.profile;

/**
 * The round plan that applies to a profile version, and where it came from: the version itself,
 * or the default for versions approved before round plans existed.
 */
public record PlanInUse(RoundPlan plan, Source source) {

    public enum Source {
        PROFILE, DEFAULT
    }

    /** @param stored the version's own plan, or null; round 1's text is filled from the rubric for the default */
    public static PlanInUse of(RoundPlan stored, String rubricChecks) {
        return stored == null
                ? new PlanInUse(DefaultRoundPlan.PLAN.withRoundOneChecks(rubricChecks), Source.DEFAULT)
                : new PlanInUse(stored, Source.PROFILE);
    }
}
