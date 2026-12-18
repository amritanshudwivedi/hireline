package com.hireline.app.goal;

import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.hireline.app.interview.InterviewSettings;
import com.hireline.core.interview.Skill;
import com.hireline.core.port.RubricLibrary;
import com.hireline.core.profile.PlanInUse;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;

/** Ties round plans to the interview rubric: round 1 always says what the AI interview really checks. */
@Service
public class RoundPlans {

    private final RubricLibrary rubrics;
    private final InterviewSettings settings;

    public RoundPlans(RubricLibrary rubrics, InterviewSettings settings) {
        this.rubrics = rubrics;
        this.settings = settings;
    }

    /** Before saving a plan the AI drafted or a recruiter edited. */
    public RoundPlan prepare(RoundPlan plan) {
        return plan == null ? null : plan.withRoundOneChecks(roundOneChecks());
    }

    /** The plan that applies to this version: its own, or the default if it was approved before round plans. */
    public PlanInUse inUse(RoleProfile profile) {
        return PlanInUse.of(profile.roundPlan(), roundOneChecks());
    }

    /** The current rubric's skills, e.g. "AI role-play with a buyer: Discovery questions, Objection handling, …". */
    String roundOneChecks() {
        return "AI role-play with a buyer: " + rubrics.load(settings.rubricVersion()).skills().stream()
                .map(Skill::name)
                .collect(Collectors.joining(", ")) + ".";
    }
}
