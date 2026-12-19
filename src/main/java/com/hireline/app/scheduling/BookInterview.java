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
import com.hireline.core.port.EmailOutbox;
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
 * through the outbox at once. Booking cancels the unsent reminders to book.
 * Once booked, the candidate can move the time from the same link (self-service), until
 * hireline.scheduling.changes-close-before the interview and at most max-changes times; the old time is freed
 * and a new confirmation goes out. The recruiter never books or moves a time. No cancelling by the candidate.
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
    private final EmailOutbox outbox;
    private final SchedulingSettings settings;
    private final TransactionTemplate tx;
    private final String publicBaseUrl;

    public BookInterview(BookingRepository bookings, CandidateRepository candidates, InterviewerRepository interviewers,
                         GoalRepository goals, RoleProfileRepository profiles, RoundPlans roundPlans, SlotSource slots,
                         QueueEmail queueEmail, EmailOutbox outbox, SchedulingSettings settings, TransactionTemplate tx,
                         @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.outbox = outbox;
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
     * @param free     the times they can pick; empty unless bookable or changeable
     * @param change   whether they can move a booked time now
     * @param changeWhy when booked but not changeable, what to tell them
     * @param changesLeft how many more times they can move it
     */
    public record View(Booking booking, boolean bookable, String why, String role, Round round, Interviewer interviewer,
                       List<Slot> free, Booking.Change change, String changeWhy, int changesLeft) {

        public boolean changeable() {
            return change == Booking.Change.ALLOWED;
        }
    }

    public Optional<View> open(String token) {
        return bookings.findByToken(token).map(booking -> {
            Candidate candidate = candidates.find(booking.candidateId()).orElseThrow();
            Instant now = Instant.now();
            boolean bookable = booking.bookable(now, candidate.stage());
            int changes = bookings.changes(booking.id()).size();
            Booking.Change change = booking.change(now, candidate.stage(), changes, settings.changesCloseBefore(),
                    settings.maxChanges());
            return new View(booking, bookable, bookable ? null : why(booking),
                    goals.find(candidate.goalId()).map(g -> g.role()).orElse("this"), round(candidate, booking),
                    interviewers.find(booking.interviewerId()).orElseThrow(),
                    bookable || change == Booking.Change.ALLOWED ? free(booking.interviewerId()) : List.of(),
                    change, changeWhy(change), Math.max(0, settings.maxChanges() - changes));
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
            outbox.cancelQueued(candidate.id(), List.of(EmailKind.BOOKING_REMINDER));
            confirm(candidate, booking, round, interviewer, slot, "Your interview is booked.", 0);
            return bookings.findByToken(token).orElseThrow();
        });
    }

    /**
     * The candidate moves their booked time. Sending the time they already have again (a double click) changes
     * nothing and is not an error.
     *
     * @throws SlotTakenException     someone took that time first, or it is not one of the free times
     * @throws InvalidInputException the time cannot be changed (not booked, too close, no changes left)
     */
    public Booking reschedule(String token, Instant start) {
        Booking booking = bookings.findByToken(token)
                .orElseThrow(() -> new InvalidInputException("This booking link is not valid."));
        if (booking.status() == Booking.Status.BOOKED && booking.slot().start().equals(start)) {
            return booking;
        }
        Candidate candidate = candidates.find(booking.candidateId()).orElseThrow();
        int changes = bookings.changes(booking.id()).size();
        Booking.Change change = booking.change(Instant.now(), candidate.stage(), changes, settings.changesCloseBefore(),
                settings.maxChanges());
        if (change != Booking.Change.ALLOWED) {
            String why = changeWhy(change);
            throw new InvalidInputException(why == null ? "This interview cannot be changed now." : why);
        }
        Slot slot = free(booking.interviewerId()).stream().filter(s -> s.start().equals(start)).findFirst()
                .orElseThrow(SlotTakenException::new);
        Interviewer interviewer = interviewers.find(booking.interviewerId()).orElseThrow();
        Round round = round(candidate, booking);
        return tx.execute(status -> {
            if (!bookings.reschedule(booking.id(), booking.slot(), slot)) { // changed or closed since the checks
                throw new InvalidInputException("This booking changed meanwhile. Reload the page.");
            }
            // The earlier confirmation, if it has not gone yet, names the old time.
            outbox.cancelQueued(candidate.id(), List.of(EmailKind.BOOKING_CONFIRMED, EmailKind.INTERVIEWER_BOOKING));
            confirm(candidate, booking, round, interviewer, slot,
                    "Your interview has moved to a new time (was " + booking.slot().label(settings.zone()) + ").",
                    changes + 1);
            return bookings.findByToken(token).orElseThrow();
        });
    }

    private void confirm(Candidate candidate, Booking booking, Round round, Interviewer interviewer, Slot slot,
                         String intro, int changesSoFar) {
        String changeLine = changeLine(slot.start(), Instant.now(), settings.maxChanges() - changesSoFar,
                settings.changesCloseBefore(), publicBaseUrl + "/book/" + booking.token());
        queueEmail.queue(candidate.id(), candidate.email(), EmailKind.BOOKING_CONFIRMED, booking.forStage(), Map.of(
                "name", candidate.name(),
                "role", goals.find(candidate.goalId()).map(g -> g.role()).orElse("this"),
                "intro", intro,
                "roundNumber", String.valueOf(booking.forStage().roundNumber()),
                "roundName", round == null ? "Interview" : round.name(),
                "interviewerName", interviewer.name(),
                "interviewerRole", interviewer.role(),
                "when", slot.label(settings.zone()),
                "changeLine", changeLine,
                "deleteLink", publicBaseUrl + "/privacy/" + candidate.accessToken()), Duration.ZERO);
        // The interviewer hears too, with the link to their page (the candidate's resume and the feedback form).
        if (interviewer.email() != null && !interviewer.email().isBlank()) {
            queueEmail.queue(candidate.id(), interviewer.email(), EmailKind.INTERVIEWER_BOOKING, booking.forStage(), Map.of(
                    "interviewerName", interviewer.name(),
                    "candidateName", candidate.name(),
                    "role", goals.find(candidate.goalId()).map(g -> g.role()).orElse("this role"),
                    "roundNumber", String.valueOf(booking.forStage().roundNumber()),
                    "roundName", round == null ? "Interview" : round.name(),
                    "checks", round == null || round.checks() == null ? "-" : round.checks(),
                    "when", slot.label(settings.zone()),
                    "moved", changesSoFar == 0 ? "A candidate booked a time with you." : "A candidate moved their interview with you. " + intro,
                    // Opens this candidate's details: the page shows one candidate at a time.
                    "pageLink", publicBaseUrl + "/interviewer/" + interviewer.accessToken() + "?c=" + candidate.id()),
                    Duration.ZERO);
        }
    }

    /**
     * The confirmation's line on changing the time: the booking link with the changes left and the cutoff, or,
     * when no change is left or the interview is already within the cutoff, to reply instead.
     */
    static String changeLine(Instant slotStart, Instant now, int changesLeft, Duration closesBefore, String link) {
        if (changesLeft <= 0 || !now.isBefore(slotStart.minus(closesBefore))) {
            return "This time can no longer be changed online. If it does not work for you, reply to this email.";
        }
        return "Need another time? Change it here until " + hours(closesBefore) + " before the interview ("
                + (changesLeft == 1 ? "one more change" : changesLeft + " changes") + " left): " + link;
    }

    /** "24 hours", "2 days". */
    static String hours(Duration d) {
        long h = d.toHours();
        return h % 24 == 0 && h >= 48 ? h / 24 + " days" : h + " hours";
    }

    /** Why a booked time cannot be moved now, in the candidate's words; null when it can (or nothing is booked). */
    private String changeWhy(Booking.Change change) {
        return switch (change) {
            case ALLOWED, NOT_BOOKED -> null;
            case TOO_LATE -> "Changes close " + hours(settings.changesCloseBefore()) + " before the interview. "
                    + "If this time no longer works, reply to your confirmation email to reach the recruiter.";
            case NO_CHANGES_LEFT -> "You have changed the time " + settings.maxChanges() + " times, the most allowed. "
                    + "If this time no longer works, reply to your confirmation email to reach the recruiter.";
        };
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
            case EXPIRED -> "This link has expired: the time to book has passed, so it no longer takes bookings. "
                    + "Reply to the email it came in to reach the recruiter.";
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
