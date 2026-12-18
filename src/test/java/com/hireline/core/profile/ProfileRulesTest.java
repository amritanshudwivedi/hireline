package com.hireline.core.profile;

import static com.hireline.core.profile.Importance.MUST;
import static com.hireline.core.profile.Importance.NICE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ProfileRulesTest {

    private static final Criterion B2B = new Criterion("B2B sales", MUST, 8, "core of the job");
    private static final Criterion CRM = new Criterion("CRM tools", NICE, 4, "");

    @Test
    void acceptsAValidProfile() {
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(B2B, CRM), DefaultRoundPlan.PLAN))).isEmpty();
    }

    @Test
    void requiresRoleTargetAndCriteria() {
        assertThat(ProfileRules.check(new ProfileDraft(" ", 0, null, List.of(), DefaultRoundPlan.PLAN)))
                .containsExactly("Role is required.", "Target hires must be at least 1.", "Add at least one criterion.");
    }

    @Test
    void requiresAtLeastOneMustHave() {
        assertThat(ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(CRM), DefaultRoundPlan.PLAN)))
                .containsExactly("At least one criterion must be a must-have.");
    }

    @Test
    void checksEachCriterion() {
        var problems = ProfileRules.check(new ProfileDraft("SDR", 20, null, List.of(
                B2B,
                new Criterion("", NICE, 5, ""),
                new Criterion("Cold calling", NICE, 11, ""),
                new Criterion("b2b SALES", NICE, 3, "")), DefaultRoundPlan.PLAN));

        assertThat(problems).containsExactly(
                "Criterion 2 needs a name.",
                "'Cold calling': weight must be between 1 and 10.",
                "'b2b SALES' is listed twice.");
    }
}
