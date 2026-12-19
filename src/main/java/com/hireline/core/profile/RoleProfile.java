package com.hireline.core.profile;

import java.time.Instant;
import java.util.List;

import com.hireline.core.goal.Intake;
import com.hireline.core.interview.InterviewSpec;

/**
 * A saved version of a goal's screening criteria.
 * Draft while approvedBy is null; once approved it never changes (edits create a new version).
 *
 * @param promptVersion prompt version of the AI draft this version descends from
 * @param model         model that produced that AI draft
 * @param roundPlan     the rounds after screening; null for versions approved before round plans
 *                      (code then uses {@link DefaultRoundPlan}, see {@link PlanInUse})
 * @param interviewSpec the AI interview for round 1; null for versions from before step 5c
 *                      (code then uses the built-in default spec)
 * @param jobDescription for the public job page; null on versions from before the AI intake
 * @param intake        the questions and answers this version was drafted from; null if none
 */
public record RoleProfile(
        long id,
        long goalId,
        int version,
        List<Criterion> criteria,
        RoundPlan roundPlan,
        InterviewSpec interviewSpec,
        String promptVersion,
        String model,
        String approvedBy,
        Instant approvedAt,
        JobDescription jobDescription,
        Intake intake) {

    public RoleProfile {
        criteria = List.copyOf(criteria);
    }

    public boolean isApproved() {
        return approvedAt != null;
    }
}
