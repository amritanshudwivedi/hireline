package com.hireline.app.interviewer;

import java.time.Instant;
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
     * @param round     the round's plan entry (name, what it checks); null if the plan is not known
     * @param when      the booked time, in IST; null until the candidate books
     * @param sent      their newest feedback for this visit to the round; null if none yet
     */
    public record Item(Candidate candidate, String role, Stage stage, Round round, String when, RoundFeedback sent) {
    }

    public record Page(Interviewer interviewer, List<Item> items) {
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

    /** Empty for a link that is not an interviewer's. */
    public Optional<Page> forToken(String token) {
        return interviewers.findByToken(token).map(interviewer -> new Page(interviewer,
                interviewers.candidatesInTheirRounds(interviewer.id()).stream()
                        .flatMap(id -> candidates.find(id).stream())
                        .map(c -> item(c, interviewer.id()))
                        .toList()));
    }

    private Item item(Candidate candidate, long interviewerId) {
        Stage stage = candidate.stage();
        String when = bookings.findByCandidate(candidate.id()).stream()
                .filter(b -> b.forStage() == stage && b.status() == Booking.Status.BOOKED && b.slot() != null)
                .findFirst().map(b -> b.slot().label(settings.zone())).orElse(null);
        Instant entered = events.findByCandidate(candidate.id()).stream()
                .filter(logged -> logged.event().to() == stage)
                .reduce((first, second) -> second).map(logged -> logged.at()).orElse(Instant.MIN);
        RoundFeedback sent = feedback.findByCandidate(candidate.id()).stream()
                .filter(f -> f.forStage() == stage && f.createdAt().isAfter(entered)
                        && f.source() == RoundFeedback.Source.INTERVIEWER && Long.valueOf(interviewerId).equals(f.interviewerId()))
                .findFirst().orElse(null);
        String role = goals.find(candidate.goalId()).map(g -> g.role()).orElse(null);
        return new Item(candidate, role, stage, round(candidate), when, sent);
    }

    private Round round(Candidate candidate) {
        if (candidate.roundPlanVersion() == null) {
            return null;
        }
        return profiles.find(candidate.goalId(), candidate.roundPlanVersion()).map(p -> {
            RoundPlan plan = roundPlans.inUse(p).plan();
            int n = candidate.stage().roundNumber();
            return n <= plan.size() ? plan.round(n) : null;
        }).orElse(null);
    }
}
