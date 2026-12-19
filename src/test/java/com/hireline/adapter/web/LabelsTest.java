package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.email.EmailKind;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

class LabelsTest {

    private final Labels labels = new Labels("Asia/Kolkata");

    @Test
    void stagesUseTheRoundPlansNames() {
        RoundPlan plan = new RoundPlan(List.of(new Round("AI interview", RoundOwner.AI, null, "x"),
                new Round("Deal review", RoundOwner.HUMAN, "Sales manager", "y"),
                new Round("Final", RoundOwner.HUMAN, "Head of sales", "z")));
        assertThat(labels.stage(Stage.ROUND_2, plan)).isEqualTo("Round 2: Deal review");
        assertThat(labels.stage(Stage.ROUND_2, null)).isEqualTo("Round 2");
        assertThat(labels.stage(Stage.APPLIED, null)).isEqualTo("Applied");
        assertThat(labels.stage(Stage.REJECTED, plan)).isEqualTo("Rejected");
    }

    @Test
    void timesAreInIstAndReadable() {
        Instant at = Instant.parse("2026-12-19T07:28:57Z");
        assertThat(labels.time(at)).isIn("19 Dec, 12:58", "19 Dec 2026, 12:58"); // the year only when not this year
        assertThat(labels.time(Instant.parse("2020-01-02T00:00:00Z"))).isEqualTo("2 Jan 2020, 05:30");
        assertThat(labels.time(null)).isEmpty();
        assertThat(labels.day(LocalDate.of(2027, 3, 31))).isEqualTo("31 Mar 2027");
    }

    @Test
    void actorsKindsAndEnumsInPlainWords() {
        StageEvent byAgent = new StageEvent(1, Stage.APPLIED, Stage.SCREENED, Actor.RECRUITER, "r", null, false, null,
                StageEvent.Source.AGENT);
        assertThat(labels.actor(byAgent)).isEqualTo("Recruiter (pipeline agent)");
        assertThat(labels.emailKind(EmailKind.INTERVIEW_INVITE)).isEqualTo("Invite");
        assertThat(labels.words(InterviewStatus.IN_PROGRESS)).isEqualTo("In progress");
    }
}
