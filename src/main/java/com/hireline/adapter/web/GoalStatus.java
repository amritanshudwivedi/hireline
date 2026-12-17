package com.hireline.adapter.web;

import com.hireline.core.goal.HiringGoal;
import com.hireline.core.profile.RoleProfile;

/**
 * Where a goal stands, in the recruiter's words: is the AI still working, did it fail,
 * or is a profile waiting for approval?
 *
 * @param css badge style: pending, approved or failed
 */
record GoalStatus(String label, String css) {

    static GoalStatus of(HiringGoal goal, RoleProfile latestProfile) {
        return switch (goal.draftStatus()) {
            case DRAFTING -> new GoalStatus("AI drafting…", "");
            case FAILED -> new GoalStatus("Draft failed", "failed");
            case READY -> latestProfile.isApproved()
                    ? new GoalStatus("v" + latestProfile.version() + " approved", "approved")
                    : new GoalStatus("v" + latestProfile.version() + " draft · needs approval", "pending");
        };
    }
}
