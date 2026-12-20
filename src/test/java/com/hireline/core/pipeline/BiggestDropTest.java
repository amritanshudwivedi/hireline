package com.hireline.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.hireline.core.candidate.Stage;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.profile.Importance;

/** Where the funnel loses the most people, and the most common reason there. */
class BiggestDropTest {

    @Test
    void theLowestShareMovingOnWinsAmongStepsWithEnoughDecisions() {
        Funnel.Step screening = new Funnel.Step(Stage.APPLIED, Stage.SCREENED, StepKind.SCREENING, 6, 4, true, 0.6);
        Funnel.Step interview = new Funnel.Step(Stage.ROUND_1, Stage.ROUND_2, StepKind.AI_INTERVIEW, 1, 3, false, 0.5);
        Funnel.Step tooFew = new Funnel.Step(Stage.ROUND_2, Stage.ROUND_3, StepKind.HUMAN_ROUND, 0, 2, false, 0.5);

        assertThat(BiggestDrop.pick(List.of(screening, interview, tooFew))).contains(interview); // 25%, not the assumed 50%
        assertThat(BiggestDrop.pick(List.of(tooFew))).isEmpty();
    }

    @Test
    void theMustHaveMissedMostOftenCountsOnlyAVerifiedYesAsMet() {
        var missed = BiggestDrop.mostMissedMustHave(List.of("B2B sales", "Cold calling"), List.of(
                List.of(BarChangeTest.no("B2B sales"), BarChangeTest.yes("Cold calling")),
                List.of(BarChangeTest.no("B2B sales"), BarChangeTest.no("Cold calling")),
                List.of(BarChangeTest.yes("B2B sales"),
                        new com.hireline.core.resume.ResumeFact("Cold calling", com.hireline.core.resume.Match.YES, "v",
                                "not in the resume", false, "v1", "fake"))));

        assertThat(missed).contains(new BiggestDrop.Count("B2B sales", 2, 3)); // a tie at 2 goes to the first name
    }

    @Test
    void theWeakestSkillIsTheOneMostOftenBelowThree() {
        var weak = BiggestDrop.weakestSkill(List.of(
                List.of(skill("Discovery", 2), skill("Objection handling", 4)),
                List.of(skill("Discovery", 1), skill("Objection handling", 2)),
                List.of(skill("Discovery", 2))));

        assertThat(weak).contains(new BiggestDrop.Count("Discovery", 3, 3));
    }

    private static SkillScore skill(String name, int score) {
        return new SkillScore(name, Importance.MUST, score, "this is the candidate's own quote", "r", true, false);
    }
}
