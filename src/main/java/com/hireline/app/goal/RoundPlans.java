package com.hireline.app.goal;

import org.springframework.stereotype.Service;

import com.hireline.app.interview.InterviewSpecs;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.profile.PlanInUse;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;

/** Ties round plans to the interview spec: round 1 always says what that profile's AI interview really checks. */
@Service
public class RoundPlans {

    static final int MAX_ROUND_ONE_TEXT = 300;

    private final InterviewSpecs specs;

    public RoundPlans(InterviewSpecs specs) {
        this.specs = specs;
    }

    /** Before saving a plan the AI drafted or a recruiter edited, with the spec saved alongside it. */
    public RoundPlan prepare(RoundPlan plan, InterviewSpec spec) {
        return plan == null ? null : plan.withRoundOneChecks(roundOneChecks(spec == null ? specs.defaultSpec() : spec));
    }

    /** The plan that applies to this version: its own, or the default if it was approved before round plans. */
    public PlanInUse inUse(RoleProfile profile) {
        return PlanInUse.of(profile.roundPlan(), roundOneChecks(specs.forProfile(profile)));
    }

    /** The spec's skills, e.g. "AI role-play: Discovery questions, Objection handling, …". */
    static String roundOneChecks(InterviewSpec spec) {
        String text = "AI role-play: " + String.join(", ", spec.skillNames()) + ".";
        return text.length() <= MAX_ROUND_ONE_TEXT ? text : text.substring(0, MAX_ROUND_ONE_TEXT - 1) + "…";
    }
}
