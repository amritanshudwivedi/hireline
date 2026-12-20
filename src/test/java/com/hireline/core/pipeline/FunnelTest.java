package com.hireline.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hireline.core.candidate.Stage;
import com.hireline.core.pipeline.Funnel.Move;
import com.hireline.core.pipeline.Funnel.Path;

class FunnelTest {

    /** Rates chosen so the products are easy to check by hand. */
    static final Map<StepKind, Double> ASSUMED = Map.of(StepKind.SCREENING, 0.5, StepKind.INVITE, 1.0,
            StepKind.AI_INTERVIEW, 0.5, StepKind.HUMAN_ROUND, 0.5, StepKind.OFFER, 1.0);

    @Test
    void rateToHireMultipliesEveryStepAfterTheStage() {
        Funnel.Forecast f = Funnel.forecast(2, 3, List.of(), ASSUMED, 10);

        // Steps: A→S .5, S→R1 1, R1→R2 .5, R2→R3 .5, R3→O .5, O→H 1
        assertThat(f.row(Stage.OFFER).rateToHire()).isEqualTo(1.0);
        assertThat(f.row(Stage.ROUND_3).rateToHire()).isEqualTo(0.5);
        assertThat(f.row(Stage.ROUND_2).rateToHire()).isEqualTo(0.25);
        assertThat(f.row(Stage.SCREENED).rateToHire()).isEqualTo(0.125);
        assertThat(f.row(Stage.APPLIED).rateToHire()).isEqualTo(0.0625);
        assertThat(f.steps()).hasSize(6).allMatch(step -> !step.measured());
    }

    @Test
    void onTrackWhenHiresPlusExpectedReachTheTarget() {
        List<Path> paths = new ArrayList<>(List.of(at(Stage.HIRED)));
        for (int i = 0; i < 4; i++) {
            paths.add(at(Stage.ROUND_2));
        }
        Funnel.Forecast f = Funnel.forecast(2, 3, paths, ASSUMED, 10);

        assertThat(f.hired()).isEqualTo(1);
        assertThat(f.expectedHires()).isEqualTo(2.0); // 1 hired + 4 × 0.25
        assertThat(f.isShort()).isFalse();
        assertThat(f.neededAt()).allSatisfy((stage, needed) -> assertThat(needed).isZero());
    }

    @Test
    void shortTellsHowManyMoreAreNeededAtEachStage() {
        List<Path> paths = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            paths.add(at(Stage.APPLIED));
        }
        Funnel.Forecast f = Funnel.forecast(2, 3, paths, ASSUMED, 10);

        assertThat(f.expectedHires()).isEqualTo(0.5); // 8 × 0.0625
        assertThat(f.shortBy()).isEqualTo(2);           // 1.5 rounded up
        assertThat(f.neededAt().get(Stage.APPLIED)).isEqualTo(24);  // 1.5 / 0.0625
        assertThat(f.neededAt().get(Stage.SCREENED)).isEqualTo(12); // 1.5 / 0.125
    }

    @Test
    void aStepIsMeasuredOnceItHasEnoughDecisionsAndAnUndoneRejectDoesNotCount() {
        List<Path> paths = List.of(
                new Path(Stage.SCREENED, List.of(entry(), new Move(Stage.APPLIED, Stage.SCREENED))),
                new Path(Stage.ROUND_1, List.of(entry(), new Move(Stage.APPLIED, Stage.SCREENED),
                        new Move(Stage.SCREENED, Stage.ROUND_1))),
                new Path(Stage.REJECTED, List.of(entry(), new Move(Stage.APPLIED, Stage.REJECTED))),
                // rejected, then the reject was undone: no decision yet
                new Path(Stage.APPLIED, List.of(entry(), new Move(Stage.APPLIED, Stage.REJECTED),
                        new Move(Stage.REJECTED, Stage.APPLIED))));

        Funnel.Step screening = Funnel.forecast(2, 3, paths, ASSUMED, 3).steps().getFirst();
        assertThat(screening.passed()).isEqualTo(2);
        assertThat(screening.failed()).isEqualTo(1);
        assertThat(screening.measured()).isTrue();
        assertThat(screening.rate()).isCloseTo(2.0 / 3, within(1e-9));

        Funnel.Step notEnough = Funnel.forecast(2, 3, paths, ASSUMED, 4).steps().getFirst();
        assertThat(notEnough.measured()).isFalse();
        assertThat(notEnough.rate()).isEqualTo(0.5);
    }

    /** The funnel chart: everyone who got to a stage, whether still there, moved on or rejected from it. */
    @Test
    void reachedCountsEveryoneWhoGotToAStage() {
        List<Path> paths = List.of(at(Stage.APPLIED), at(Stage.APPLIED),
                new Path(Stage.REJECTED, List.of(entry(), new Move(Stage.APPLIED, Stage.REJECTED))),
                new Path(Stage.ROUND_1, List.of(entry(), new Move(Stage.APPLIED, Stage.SCREENED),
                        new Move(Stage.SCREENED, Stage.ROUND_1))),
                new Path(Stage.REJECTED, List.of(entry(), new Move(Stage.APPLIED, Stage.SCREENED),
                        new Move(Stage.SCREENED, Stage.REJECTED))));
        Funnel.Forecast f = Funnel.forecast(2, 3, paths, ASSUMED, 10);

        assertThat(f.reached(Stage.APPLIED)).isEqualTo(5);
        assertThat(f.reached(Stage.SCREENED)).isEqualTo(2); // one moved on, one rejected from it
        assertThat(f.reached(Stage.ROUND_1)).isEqualTo(1);
        assertThat(f.reached(Stage.ROUND_2)).isZero();
        assertThat(f.reached(Stage.HIRED)).isZero();
    }

    /** Code review: someone pinned to a shorter plan, whose last round reads as the current last, counts at every
     *  round before it too, so the funnel never widens further down. */
    @Test
    void someoneOnAShorterPlanCountsAtEveryRoundUpToWhereTheyAre() {
        Path shorter = new Path(Stage.ROUND_3, List.of(entry(), new Move(Stage.APPLIED, Stage.SCREENED),
                new Move(Stage.SCREENED, Stage.ROUND_1), new Move(Stage.ROUND_1, Stage.ROUND_2),
                new Move(Stage.ROUND_2, Stage.ROUND_3)), 3);
        Funnel.Forecast f = Funnel.forecast(2, 5, List.of(shorter), ASSUMED, 10);

        assertThat(f.row(Stage.ROUND_5).count()).isEqualTo(1);
        for (Stage stage : Funnel.order(5).subList(0, 7)) {
            assertThat(f.reached(stage)).as(stage.name()).isEqualTo(1);
        }
        assertThat(f.reached(Stage.OFFER)).isZero();
    }

    @Test
    void aCandidateOnALongerOlderPlanCountsAsInTheLastRound() {
        Funnel.Forecast f = Funnel.forecast(2, 3, List.of(at(Stage.ROUND_5)), ASSUMED, 10);
        assertThat(f.row(Stage.ROUND_3).count()).isEqualTo(1);
    }

    /** Code review: "add about 0 more applicants" while short. A 0% step blocks the needed numbers instead. */
    @Test
    void aStepNobodyPassesBlocksTheNeededNumbers() {
        Map<StepKind, Double> noOffers = new java.util.EnumMap<>(ASSUMED);
        noOffers.put(StepKind.OFFER, 0.0);
        Funnel.Forecast f = Funnel.forecast(2, 3, List.of(at(Stage.APPLIED)), noOffers, 10);
        assertThat(f.isShort()).isTrue();
        assertThat(f.neededAt()).doesNotContainKey(Stage.APPLIED);
        assertThat(f.blockedAt()).get().extracting(Funnel.Step::from).isEqualTo(Stage.OFFER);
    }

    /** Code review: a candidate on an older 5-round plan, read on today's 3-round plan. */
    @Test
    void aLongerOlderPlanCollapsesItsMiddleRoundsWithoutLosingPasses() {
        Path fiveRounds = new Path(Stage.OFFER, List.of(entry(), new Move(Stage.APPLIED, Stage.SCREENED),
                new Move(Stage.SCREENED, Stage.ROUND_1), new Move(Stage.ROUND_1, Stage.ROUND_2),
                new Move(Stage.ROUND_2, Stage.ROUND_3), new Move(Stage.ROUND_3, Stage.ROUND_4),
                new Move(Stage.ROUND_4, Stage.ROUND_5), new Move(Stage.ROUND_5, Stage.OFFER)), 5);
        Path rejectedInRoundFour = new Path(Stage.REJECTED, List.of(entry(), new Move(Stage.ROUND_3, Stage.ROUND_4),
                new Move(Stage.ROUND_4, Stage.REJECTED)), 5);

        Funnel.Forecast f = Funnel.forecast(2, 3, List.of(fiveRounds, rejectedInRoundFour), ASSUMED, 1);

        // Round 4 of 5 maps to round 2 of 3 (capped below the last): the reject counts there, not in round 3.
        assertThat(step(f, Stage.ROUND_2)).extracting(Funnel.Step::passed, Funnel.Step::failed).containsExactly(1, 1);
        assertThat(step(f, Stage.ROUND_3)).extracting(Funnel.Step::passed, Funnel.Step::failed).containsExactly(1, 0);
        assertThat(f.row(Stage.OFFER).count()).isEqualTo(1);
    }

    /** Code review: a candidate on an older 3-round plan, read on today's 5-round plan. */
    @Test
    void aShorterOlderPlanKeepsItsLastRoundLast() {
        Path threeRounds = new Path(Stage.ROUND_3, List.of(entry(), new Move(Stage.ROUND_2, Stage.ROUND_3)), 3);
        Path offered = new Path(Stage.OFFER, List.of(entry(), new Move(Stage.ROUND_3, Stage.OFFER)), 3);

        Funnel.Forecast f = Funnel.forecast(2, 5, List.of(threeRounds, offered), ASSUMED, 1);

        assertThat(f.row(Stage.ROUND_5).count()).isEqualTo(1);    // one step from an offer, as on their own plan
        assertThat(step(f, Stage.ROUND_5).passed()).isEqualTo(1); // their round 3 → offer counts as the last step
        assertThat(step(f, Stage.ROUND_2).passed()).isEqualTo(1); // round 2 → their last round is a pass forward
    }

    private static Funnel.Step step(Funnel.Forecast f, Stage from) {
        return f.steps().stream().filter(s -> s.from() == from).findFirst().orElseThrow();
    }

    private static Path at(Stage stage) {
        return new Path(stage, List.of(entry()));
    }

    private static Move entry() {
        return new Move(null, Stage.APPLIED);
    }
}
