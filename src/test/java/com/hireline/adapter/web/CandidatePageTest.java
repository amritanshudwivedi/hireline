package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hireline.app.scheduling.BookingLinks;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.Slot;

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

    @Test
    void anInterviewerIsPickedOnlyWhenTheirRoleFitsTheRound() {
        List<Interviewer> people = List.of(new Interviewer(1, "Kavya Menon", "Sales manager", "s", true),
                new Interviewer(4, "Rohan Kapoor", "Regional head of sales", "s", true),
                new Interviewer(7, "Ishaan Malhotra", "Senior SDR", "s", true));
        assertThat(CandidatePage.suggestedInterviewer(round("Senior SDR"), people)).isEqualTo(7L);
        assertThat(CandidatePage.suggestedInterviewer(round("sales manager"), people)).isEqualTo(1L);
        assertThat(CandidatePage.suggestedInterviewer(round("Head of sales"), people)).isEqualTo(4L);
        assertThat(CandidatePage.suggestedInterviewer(round("Finance partner"), people)).isNull();
        assertThat(CandidatePage.suggestedInterviewer(round(null), people)).isNull();
    }

    @Test
    void theRoundStatusSaysWhoAndWhen() {
        Instant now = Instant.now();
        Booking open = new Booking(1, 1, Stage.ROUND_2, 1, "t", Booking.Status.OPEN, now.plus(Duration.ofDays(5)),
                null, null, null, now);
        Instant start = now.plus(Duration.ofDays(1));
        Booking booked = new Booking(1, 1, Stage.ROUND_2, 1, "t", Booking.Status.BOOKED, now.plus(Duration.ofDays(5)),
                new Slot(start, start.plus(Duration.ofHours(1))), now, null, now);

        CandidatePage.InRound waiting = CandidatePage.inRound(Stage.ROUND_2, line(open, null), false, null, now);
        assertThat(waiting.text()).isEqualTo("Round 2: waiting for the candidate to book a time with Kavya Menon");
        CandidatePage.InRound bookedIn = CandidatePage.inRound(Stage.ROUND_2, line(booked, "Tue 22 Dec, 11:00 IST"), false, null, now);
        assertThat(bookedIn.text()).isEqualTo("Round 2: interview booked for Tue 22 Dec, 11:00 IST with Kavya Menon");
        assertThat(CandidatePage.inRound(Stage.ROUND_2, null, false, "Arjun Bhatia", now).text())
                .isEqualTo("Round 2: waiting for feedback from Arjun Bhatia");
        CandidatePage.InRound in = CandidatePage.inRound(Stage.ROUND_2, line(booked, "x"), true, null, now);
        assertThat(in.text()).isEqualTo("Round 2: feedback in, ready to decide");
        assertThat(in.badge()).isEqualTo("feedback in");
        assertThat(CandidatePage.inRound(Stage.OFFER, null, true, null, now)).isNull();
    }

    private static Round round(String ownerRole) {
        return new Round("Mock cold call", RoundOwner.HUMAN, ownerRole, "x");
    }

    private static BookingLinks.Line line(Booking b, String when) {
        return new BookingLinks.Line(b, b.state(Instant.now()), "Round 2", "Kavya Menon", when, "x", "link");
    }

    private static StageEvent.Logged logged(Stage from, Stage to) {
        return new StageEvent.Logged(new StageEvent(1, from, to, Actor.RECRUITER, "r", null, false, null, null),
                null, null, Instant.now());
    }
}
