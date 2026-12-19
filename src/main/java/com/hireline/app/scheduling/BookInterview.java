package com.hireline.app.scheduling;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.InvalidInputException;
import com.hireline.app.email.QueueEmail;
import com.hireline.app.goal.RoundPlans;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.email.EmailKind;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.SlotSource;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.Slot;
import com.hireline.core.scheduling.SlotTakenException;

/**
 * The candidate's booking page (no login: the private link is the key). They see the interviewer's free slots
 * (seeded availability minus what is already booked in HireLine) and pick one. The database's unique index is
 * what stops a double booking; whoever comes second is asked to pick another time. A confirmation email goes
 * through the outbox at once. No rebooking or cancelling by the candidate yet.
 */
@Service
public class BookInterview {

    private final BookingRepository bookings;
    private final CandidateRepository candidates;
    private final InterviewerRepository interviewers;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final RoundPlans roundPlans;
    private final SlotSource slots;
    private final QueueEmail queueEmail;
    private final SchedulingSettings settings;
    private final TransactionTemplate tx;
    private final String publicBaseUrl;

    public BookInterview(BookingRepository bookings, CandidateRepository candidates, InterviewerRepository interviewers,
                         GoalRepository goals, RoleProfileRepository profiles, RoundPlans roundPlans, SlotSource slots,
                         QueueEmail queueEmail, SchedulingSettings settings, TransactionTemplate tx,
                         @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.bookings = bookings;
        this.candidates = candidates;
        this.interviewers = interviewers;
        this.goals = goals;
        this.profiles = profiles;
        this.roundPlans = roundPlans;
        this.slots = slots;
        this.queueEmail = queueEmail;
        this.settings = settings;
        this.tx = tx;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    /**
     * What the page shows.
     *
     * @param bookable the candidate can pick a time now
     * @param why      when not bookable, what to tell them (null when booked: the page shows the booking)
     * @param free     the times they can pick; empty unless bookable
     */
    public record View(Booking booking, boolean bookable, String why, String role, Round round, Interviewer interviewer,
                       List<Slot> free) {
    }

    public Optional<View> open(String token) {
        return bookings.findByToken(token).map(booking -> {
            Candidate candidate = candidates.find(booking.candidateId()).orElseThrow();
            boolean bookable = booking.bookable(Instant.now(), candidate.stage());
            return new View(booking, bookable, bookable ? null : why(booking),
                    goals.find(candidate.goalId()).map(g -> g.role()).orElse("this"), round(candidate, booking),
                    interviewers.find(booking.interviewerId()).orElseThrow(),
                    bookable ? free(booking.interviewerId()) : List.of());
        });
    }

    /**
     * @throws SlotTakenException     someone took that time first, or it is not one of the free times
     * @throws InvalidInputException the link cannot be used (unknown, used, expired, or the candidate moved on)
     */
    public Booking book(String token, Instant start) {
        Booking booking = bookings.findByToken(token)
                .orElseThrow(() -> new InvalidInputException("This booking link is not valid."));
        Candidate candidate = candidates.find(booking.candidateId()).orElseThrow();
        if (!booking.bookable(Instant.now(), candidate.stage())) {
            String why = why(booking);
            throw new InvalidInputException(why == null ? "This interview is already booked." : why);
        }
        Slot slot = free(booking.interviewerId()).stream().filter(s -> s.start().equals(start)).findFirst()
                .orElseThrow(SlotTakenException::new);
        Interviewer interviewer = interviewers.find(booking.interviewerId()).orElseThrow();
        Round round = round(candidate, booking);
        return tx.execute(status -> {
            if (!bookings.book(booking.id(), slot)) { // used, expired or closed by a move since the checks above
                throw new InvalidInputException("This link is no longer open. Reload the page.");
            }
            queueEmail.queue(candidate.id(), candidate.email(), EmailKind.BOOKING_CONFIRMED, booking.forStage(), Map.of(
                    "name", candidate.name(),
                    "role", goals.find(candidate.goalId()).map(g -> g.role()).orElse("this"),
                    "roundNumber", String.valueOf(booking.forStage().roundNumber()),
                    "roundName", round == null ? "Interview" : round.name(),
                    "interviewerName", interviewer.name(),
                    "interviewerRole", interviewer.role(),
                    "when", slot.label(settings.zone()),
                    "deleteLink", publicBaseUrl + "/privacy/" + candidate.accessToken()), Duration.ZERO);
            return bookings.findByToken(token).orElseThrow();
        });
    }

    /** The interviewer's free times, without those already booked in HireLine. */
    private List<Slot> free(long interviewerId) {
        Set<Instant> taken = bookings.bookedStarts(interviewerId);
        return slots.freeSlots(interviewerId, Instant.now()).stream().filter(s -> !taken.contains(s.start())).toList();
    }

    /** Why the link cannot be used, in the candidate's words; null when it is simply booked. */
    private static String why(Booking booking) {
        return switch (booking.state(Instant.now())) {
            case BOOKED -> null;
            case EXPIRED -> "This link has expired. Reply to the email it came in, and we will send you a new one.";
            case OPEN, CLOSED, RELEASED -> "This link is no longer active.";
        };
    }

    /** The round from the candidate's pinned round plan, or null if it is not in it. */
    private Round round(Candidate candidate, Booking booking) {
        if (candidate.roundPlanVersion() == null) {
            return null;
        }
        return profiles.find(candidate.goalId(), candidate.roundPlanVersion()).map(p -> {
            RoundPlan plan = roundPlans.inUse(p).plan();
            int n = booking.forStage().roundNumber();
            return n <= plan.size() ? plan.round(n) : null;
        }).orElse(null);
    }
}
