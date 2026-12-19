package com.hireline.app.interviewer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.hireline.app.goal.RoundPlans;
import com.hireline.app.scheduling.SchedulingSettings;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.scheduling.Booking;

/**
 * What an interviewer sees on their own page: the candidates now in a round they run, with the resume (to prepare)
 * and the round's booking, and the feedback they already sent for it. Never the AI's scores, the AI interview's
 * results or any recommendation: those would anchor their judgement.
 */
@Service
public class InterviewerRounds {

    /**
     * One interview of this interviewer's.
     *
     * @param stage     the round it is for
     * @param round     the round's plan entry (name, what it checks); null if the plan is not known
     * @param start     the booked time; null until the candidate books
     * @param when      the same in IST, for the page
     * @param sent      their newest feedback for this visit to the round; null if none yet
     * @param inRound   the candidate is still in this round: only then can a verdict be sent
     */
    public record Item(Candidate candidate, String role, Stage stage, Round round, Instant start, String when,
                       RoundFeedback sent, boolean inRound) {
    }

    /**
     * An interviewer's schedule. Upcoming: candidates now in their rounds whose booked time is ahead, earliest
     * first, then those who have not booked yet. Completed: interviews whose time has passed, newest first, including
     * those whose candidate has since moved on.
     */
    public record Page(Interviewer interviewer, List<Item> upcoming, List<Item> completed) {

        public enum Tab { UPCOMING, COMPLETED }

        /** The tab a candidate's interview is on (after sending a verdict, the page goes back there). */
        public Tab tabOf(long candidateId) {
            return completed.stream().anyMatch(i -> i.candidate().id() == candidateId && i.inRound())
                    ? Tab.COMPLETED : Tab.UPCOMING;
        }
    }

    private final InterviewerRepository interviewers;
    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final RoundPlans roundPlans;
    private final BookingRepository bookings;
    private final RoundFeedbackRepository feedback;
    private final StageEventRepository events;
    private final SchedulingSettings settings;

    public InterviewerRounds(InterviewerRepository interviewers, CandidateRepository candidates, GoalRepository goals,
                             RoleProfileRepository profiles, RoundPlans roundPlans, BookingRepository bookings,
                             RoundFeedbackRepository feedback, StageEventRepository events, SchedulingSettings settings) {
        this.interviewers = interviewers;
        this.candidates = candidates;
        this.goals = goals;
        this.profiles = profiles;
        this.roundPlans = roundPlans;
        this.bookings = bookings;
        this.feedback = feedback;
        this.events = events;
        this.settings = settings;
    }

    /** The interviewer's own page. Empty for a link that is not an active interviewer's. */
    public Optional<Page> forToken(String token) {
        return interviewers.findByToken(token).map(this::page);
    }

    /** The recruiter's read-only view of one interviewer's schedule (any interviewer, inactive included). */
    public Optional<Page> forInterviewer(long interviewerId) {
        return interviewers.findAll().stream().filter(i -> i.id() == interviewerId).findFirst().map(this::page);
    }

    private Page page(Interviewer interviewer) {
        Instant now = Instant.now();
        List<Item> current = interviewers.candidatesInTheirRounds(interviewer.id()).stream()
                .flatMap(id -> candidates.find(id).stream())
                .map(c -> current(c, interviewer.id()))
                .toList();
        List<Item> upcoming = current.stream().filter(i -> i.start() == null || i.start().isAfter(now))
                .sorted(Comparator.comparing(Item::start, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(i -> i.candidate().id()))
                .toList();
        List<Item> completed = new ArrayList<>(current.stream()
                .filter(i -> i.start() != null && !i.start().isAfter(now)).toList());
        // Past interviews whose candidate has left the round since (moved on, rejected): kept as a record.
        for (Booking booking : bookings.bookedFor(interviewer.id())) {
            if (booking.slot().start().isAfter(now)) {
                continue;
            }
            candidates.find(booking.candidateId())
                    .filter(c -> c.stage() != booking.forStage())
                    .ifPresent(c -> completed.add(past(c, booking, interviewer.id())));
        }
        completed.sort(Comparator.comparing(Item::start).reversed().thenComparing(i -> i.candidate().id()));
        return new Page(interviewer, upcoming, List.copyOf(completed));
    }

    /** A candidate now in one of their rounds. */
    private Item current(Candidate candidate, long interviewerId) {
        Stage stage = candidate.stage();
        Booking booked = bookings.findByCandidate(candidate.id()).stream()
                .filter(b -> b.forStage() == stage && b.status() == Booking.Status.BOOKED && b.slot() != null)
                .findFirst().orElse(null);
        Instant entered = events.findByCandidate(candidate.id()).stream()
                .filter(logged -> logged.event().to() == stage)
                .reduce((first, second) -> second).map(logged -> logged.at()).orElse(Instant.MIN);
        return item(candidate, stage, booked, interviewerId, entered, true);
    }

    /** An interview that happened, for a candidate no longer in that round. */
    private Item past(Candidate candidate, Booking booking, long interviewerId) {
        return item(candidate, booking.forStage(), booking, interviewerId, booking.createdAt(), false);
    }

    private Item item(Candidate candidate, Stage stage, Booking booked, long interviewerId, Instant since, boolean inRound) {
        RoundFeedback sent = feedback.findByCandidate(candidate.id()).stream()
                .filter(f -> f.forStage() == stage && f.createdAt().isAfter(since)
                        && f.source() == RoundFeedback.Source.INTERVIEWER && Long.valueOf(interviewerId).equals(f.interviewerId()))
                .findFirst().orElse(null);
        String role = goals.find(candidate.goalId()).map(g -> g.role()).orElse(null);
        Instant start = booked == null ? null : booked.slot().start();
        String when = booked == null ? null : booked.slot().label(settings.zone());
        return new Item(candidate, role, stage, round(candidate, stage), start, when, sent, inRound);
    }

    private Round round(Candidate candidate, Stage stage) {
        if (candidate.roundPlanVersion() == null || stage.roundNumber() < 1) {
            return null;
        }
        return profiles.find(candidate.goalId(), candidate.roundPlanVersion()).map(p -> {
            RoundPlan plan = roundPlans.inUse(p).plan();
            int n = stage.roundNumber();
            return n <= plan.size() ? plan.round(n) : null;
        }).orElse(null);
    }
}
