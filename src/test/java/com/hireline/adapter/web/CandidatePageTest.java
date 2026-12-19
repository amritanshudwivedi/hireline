package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

class CandidatePageTest {

    private final Labels labels = new Labels("Asia/Kolkata");
    private final RoundPlan plan = new RoundPlan(List.of(new Round("AI interview", RoundOwner.AI, null, "x"),
            new Round("Deal review", RoundOwner.HUMAN, "Sales manager", "y"),
            new Round("Final", RoundOwner.HUMAN, "Head of sales", "z")));

    @Test
    void theTimelineFollowsThePlanAndMarksWhereTheCandidateIs() {
        List<CandidatePage.Step> steps = CandidatePage.timeline(Stage.ROUND_2, plan, List.of(), labels);
        assertThat(steps).extracting(CandidatePage.Step::label).containsExactly("Applied", "Screened",
                "Round 1: AI interview", "Round 2: Deal review", "Round 3: Final", "Offer", "Hired");
        assertThat(steps).extracting(CandidatePage.Step::state)
                .containsExactly("done", "done", "done", "current", "todo", "todo", "todo");
    }

    @Test
    void aRejectedCandidateLeavesFromTheStageTheyWereRejectedIn() {
        List<StageEvent.Logged> history = List.of(
                logged(Stage.APPLIED, Stage.SCREENED), logged(Stage.SCREENED, Stage.ROUND_1), logged(Stage.ROUND_1, Stage.REJECTED));
        List<CandidatePage.Step> steps = CandidatePage.timeline(Stage.REJECTED, plan, history, labels);
        assertThat(steps).extracting(CandidatePage.Step::label)
                .containsExactly("Applied", "Screened", "Round 1: AI interview", "Rejected");
        assertThat(steps.getLast().state()).isEqualTo("off");
    }

    private static StageEvent.Logged logged(Stage from, Stage to) {
        return new StageEvent.Logged(new StageEvent(1, from, to, Actor.RECRUITER, "r", null, false, null, null),
                null, null, Instant.now());
    }
}
