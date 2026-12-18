package com.hireline.core.profile;

import java.util.List;

/**
 * The plan used for a profile version approved before round plans existed (its round_plan is null).
 * Approved versions never change, so code supplies this instead of rewriting old rows.
 */
public final class DefaultRoundPlan {

    public static final RoundPlan PLAN = new RoundPlan(List.of(
            new Round("AI sales role-play", RoundOwner.AI, null, ""),
            new Round("Deal review", RoundOwner.HUMAN, "Sales manager",
                    "Runs a mock deal end to end: qualifying, a short demo, and a tough negotiation."),
            new Round("Final round", RoundOwner.HUMAN, "Regional head",
                    "Judgement about a real territory and pipeline, motivation, and the hiring decision."),
            new Round("Culture fit", RoundOwner.HUMAN, "HR business partner",
                    "Team values, working style, and expectations on pay and joining date.")));

    private DefaultRoundPlan() {
    }
}
