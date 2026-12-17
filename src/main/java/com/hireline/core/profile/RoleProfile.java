package com.hireline.core.profile;

import java.time.Instant;
import java.util.List;

/**
 * A saved version of a goal's screening criteria.
 * Draft while approvedBy is null; once approved it never changes (edits create a new version).
 *
 * @param promptVersion prompt version of the AI draft this version descends from
 * @param model         model that produced that AI draft
 */
public record RoleProfile(
        long id,
        long goalId,
        int version,
        List<Criterion> criteria,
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
