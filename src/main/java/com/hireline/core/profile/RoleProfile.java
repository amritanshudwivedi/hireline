package com.hireline.core.profile;

import java.time.Instant;
import java.util.List;

/**
 * A saved version of a goal's screening criteria.
 * Draft while approvedBy is null; once approved it never changes (edits create a new version).
 *
 * @param promptVersion prompt version of the AI draft this version descends from
 * @param model         model that produced that AI draft
 * @param roundPlan     the rounds after screening; null for versions approved before round plans
 *                      (code then uses {@link DefaultRoundPlan}, see {@link PlanInUse})
 */
public record RoleProfile(
        long id,
        long goalId,
        int version,
        List<Criterion> criteria,
        RoundPlan roundPlan,
        String promptVersion,
        String model,
        String approvedBy,
        Instant approvedAt) {

    public RoleProfile {
        criteria = List.copyOf(criteria);
    }

    public boolean isApproved() {
        return approvedAt != null;
    }
}
