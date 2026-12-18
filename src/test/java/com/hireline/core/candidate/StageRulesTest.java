package com.hireline.core.candidate;

import static com.hireline.core.candidate.Stage.APPLIED;
import static com.hireline.core.candidate.Stage.HIRED;
import static com.hireline.core.candidate.Stage.OFFER;
import static com.hireline.core.candidate.Stage.REJECTED;
import static com.hireline.core.candidate.Stage.ROUND_1;
import static com.hireline.core.candidate.Stage.ROUND_2;
import static com.hireline.core.candidate.Stage.ROUND_3;
import static com.hireline.core.candidate.Stage.ROUND_4;
import static com.hireline.core.candidate.Stage.ROUND_5;
import static com.hireline.core.candidate.Stage.SCREENED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hireline.core.interview.Decision;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

class StageRulesTest {

    private static RoundPlan plan(int size) {
        List<Round> rounds = new ArrayList<>(List.of(new Round("AI role-play", RoundOwner.AI, null, "")));
        for (int i = 2; i <= size; i++) {
            rounds.add(new Round("Round " + i, RoundOwner.HUMAN, "Sales manager", "Checks " + i));
        }
        return new RoundPlan(rounds);
    }

    private static StageRules.Context at(Stage stage, int planSize) {
        return new StageRules.Context(stage, plan(planSize), null, null);
    }

    @Test
    void forwardOneStepAtATimeThroughThePlanThenOfferAndHire() {
        assertThat(StageRules.allowedMoves(at(APPLIED, 3))).containsExactly(SCREENED, REJECTED);
        assertThat(StageRules.allowedMoves(at(SCREENED, 3))).containsExactly(ROUND_1, REJECTED);
        assertThat(StageRules.allowedMoves(at(ROUND_2, 3))).containsExactly(ROUND_3, REJECTED);
        assertThat(StageRules.allowedMoves(at(ROUND_3, 3))).containsExactly(OFFER, REJECTED); // last round of 3
        assertThat(StageRules.allowedMoves(at(ROUND_3, 5))).containsExactly(ROUND_4, REJECTED);
        assertThat(StageRules.allowedMoves(at(ROUND_5, 5))).containsExactly(OFFER, REJECTED);
        assertThat(StageRules.allowedMoves(at(OFFER, 5))).containsExactly(HIRED, REJECTED);
    }

    @Test
    void hiredIsFinalAndNoStageCanBeSkippedOrGoneBackTo() {
        assertThat(StageRules.allowedMoves(at(HIRED, 3))).isEmpty();
        assertThat(StageRules.check(at(APPLIED, 3), ROUND_1, "skip", false).problems())
                .containsExactly("A candidate in APPLIED cannot move to ROUND_1.");
        assertThat(StageRules.check(at(ROUND_2, 3), ROUND_1, "back", false).ok()).isFalse();
        assertThat(StageRules.check(at(ROUND_3, 3), ROUND_4, "beyond the plan", true).ok()).isFalse();
    }

    @Test
    void withoutAnApprovedPlanAScreenedCandidateCanOnlyBeRejected() {
        assertThat(StageRules.allowedMoves(new StageRules.Context(SCREENED, null, null, null))).containsExactly(REJECTED);
    }

    @Test
    void undoGoesBackOnlyToWhereTheyWereRejectedAndNeedsAReason() {
        var rejected = new StageRules.Context(REJECTED, plan(3), ROUND_2, null);
        assertThat(StageRules.allowedMoves(rejected)).containsExactly(ROUND_2);
        assertThat(StageRules.check(rejected, ROUND_2, " ", true).problems())
                .containsExactly("Give a reason for undoing the rejection.");
        assertThat(StageRules.check(rejected, ROUND_2, "Rejected the wrong person", true).ok()).isTrue();
    }

    @Test
    void everyRejectNeedsAReason() {
        assertThat(StageRules.check(at(APPLIED, 3), REJECTED, "", false).problems())
                .containsExactly("Give a reason for the rejection.");
        assertThat(StageRules.check(at(SCREENED, 3), ROUND_1, "", false).ok()).isTrue(); // forward: optional
    }

    @Test
    void goingAgainstTheAiInterviewIsAnOverrideWithAReason() {
        var rejectedByRule = new StageRules.Context(ROUND_1, plan(3), null, Decision.REJECT);
        StageRules.Check advance = StageRules.check(rejectedByRule, ROUND_2, null, true);
        assertThat(advance.override()).isTrue();
        assertThat(advance.problems()).containsExactly(
                "This goes against the AI interview's recommendation (REJECT). Give a reason.");

        var advancedByRule = new StageRules.Context(ROUND_1, plan(3), null, Decision.ADVANCE);
        assertThat(StageRules.check(advancedByRule, REJECTED, "Weak on the call", false).override()).isTrue();
        assertThat(StageRules.check(advancedByRule, ROUND_2, null, true)).isEqualTo(new StageRules.Check(List.of(), false));

        var borderline = new StageRules.Context(ROUND_1, plan(3), null, Decision.BORDERLINE);
        assertThat(StageRules.check(borderline, ROUND_2, null, true)).isEqualTo(new StageRules.Check(List.of(), false));
    }

    @Test
    void humanRoundsNeedOneInterviewerAndOtherMovesNone() {
        assertThat(StageRules.check(at(ROUND_1, 3), ROUND_2, null, false).problems())
                .containsExactly("Choose the interviewer for ROUND_2.");
        assertThat(StageRules.check(at(SCREENED, 3), ROUND_1, null, true).problems()) // round 1 is the AI interview
                .containsExactly("Only a move into a human round takes an interviewer.");
        assertThat(StageRules.check(at(ROUND_3, 3), OFFER, null, true).ok()).isFalse();
        assertThat(StageRules.check(at(ROUND_3, 3), OFFER, null, false).ok()).isTrue();
    }
}
