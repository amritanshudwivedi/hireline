package com.hireline.core.interview;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.DefaultRoundPlan;
import com.hireline.core.profile.Importance;

class CriticalToHireTest {

    static final List<Criterion> CRITERIA = List.of(
            new Criterion("B2B sales", Importance.MUST, 8, ""),
            new Criterion("Clear spoken English", Importance.CRITICAL, 7, ""),
            new Criterion("Fluent Hindi", Importance.CRITICAL, 5, ""));

    @Test
    void theAiInterviewIfOneOfItsSkillsComesFromItElseTheFirstHumanRound() {
        InterviewSpec spec = spec(new Skill("Communication", Importance.MUST, "d", InterviewStage.CLOSE,
                "clear SPOKEN english"));

        assertThat(CriticalToHire.byRound(CRITERIA, spec, DefaultRoundPlan.PLAN)).isEqualTo(Map.of(
                1, List.of("Clear spoken English"),
                2, List.of("Fluent Hindi"))); // round 2, "Deal review", is the first run by a person
    }

    @Test
    void nothingWithoutCriticalCriteriaOrAPlan() {
        InterviewSpec spec = spec(new Skill("Communication", Importance.MUST, "d", InterviewStage.CLOSE, null));
        assertThat(CriticalToHire.byRound(CRITERIA.subList(0, 1), spec, DefaultRoundPlan.PLAN)).isEmpty();
        assertThat(CriticalToHire.byRound(CRITERIA, spec, null)).isEmpty();
    }

    private static InterviewSpec spec(Skill skill) {
        return new InterviewSpec(null, "t", "Priya", "buyer", "s", "b", "o", List.of(skill), Map.of(), Map.of());
    }
}
