package com.hireline.core.profile;

import static com.hireline.core.profile.RoundOwner.AI;
import static com.hireline.core.profile.RoundOwner.HUMAN;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class RoundPlanTest {

    private static final Round AI_ROUND = new Round("AI role-play", AI, null, "");

    private static Round human(String name) {
        return new Round(name, HUMAN, "Sales manager", "Checks " + name);
    }

    @Test
    void threeToSevenRoundsStartingWithTheAiInterview() {
        assertThat(new RoundPlan(List.of(AI_ROUND, human("B"), human("C"))).problems()).isEmpty();
        assertThat(new RoundPlan(List.of(AI_ROUND, human("B"), human("C"), human("D"), human("E"), human("F"), human("G")))
                .problems()).isEmpty();
        assertThat(new RoundPlan(List.of(AI_ROUND, human("B"))).problems()).containsExactly("Plan 3 to 7 rounds (now 2).");
        assertThat(new RoundPlan(List.of(AI_ROUND, human("B"), human("C"), human("D"), human("E"), human("F"), human("G"),
                human("H"))).problems()).containsExactly("Plan 3 to 7 rounds (now 8).");
    }

    @Test
    void roundOneMustBeAiAndTheRestHuman() {
        var problems = new RoundPlan(List.of(human("A"), new Round("Bot", AI, null, ""), human("C"))).problems();
        assertThat(problems).containsExactly("Round 1 must be the AI interview.",
                "Round 2 must be run by a person: there is only one AI interview.");
    }

    @Test
    void humanRoundsNeedANameARoleAndWhatTheyCheck() {
        var problems = new RoundPlan(List.of(AI_ROUND, new Round(" ", HUMAN, "", ""), human("C"), human("c"))).problems();
        assertThat(problems).containsExactly("Round 2 needs a name.",
                "Round 2 needs the role of who runs it, e.g. Sales manager.", "Round 2 needs what it checks.",
                "'c' is listed twice.");
    }

    @Test
    void roundOneTextComesFromTheRubric() {
        RoundPlan plan = new RoundPlan(List.of(new Round("AI role-play", AI, null, "whatever the AI wrote"),
                human("B"), human("C"))).withRoundOneChecks("Discovery, Objection handling");
        assertThat(plan.round(1).checks()).isEqualTo("Discovery, Objection handling");
        assertThat(plan.round(2).checks()).isEqualTo("Checks B");
    }

    @Test
    void aVersionWithoutAPlanUsesTheDefault() {
        PlanInUse legacy = PlanInUse.of(null, "Rubric skills");
        assertThat(legacy.source()).isEqualTo(PlanInUse.Source.DEFAULT);
        assertThat(legacy.plan().size()).isEqualTo(4);
        assertThat(legacy.plan().round(1).checks()).isEqualTo("Rubric skills");
        assertThat(legacy.plan().problems()).isEmpty();

        RoundPlan own = new RoundPlan(List.of(AI_ROUND, human("B"), human("C")));
        assertThat(PlanInUse.of(own, "Rubric skills")).isEqualTo(new PlanInUse(own, PlanInUse.Source.PROFILE));
    }
}
