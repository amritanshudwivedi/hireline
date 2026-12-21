package com.hireline.core.port;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.hireline.core.candidate.Stage;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.BookingChange;
import com.hireline.core.scheduling.Slot;

/** Booking links and booked slots. Expiry and "still ahead" use the database clock. */
public interface BookingRepository {

    /** A new OPEN link, valid for {@code validFor} from now. */
    Booking createLink(long candidateId, Stage forStage, long interviewerId, String token, Duration validFor);

    Optional<Booking> findByToken(String token);

    /** Newest first. */
    List<Booking> findByCandidate(long candidateId);

    /** This interviewer's booked interviews, past and ahead (a move frees a time still ahead; a past one stays). */
    List<Booking> bookedFor(long interviewerId);

    /** For a goal's board: each candidate's newest booking. */
    java.util.Map<Long, Booking> latestByGoal(long goalId);

    /** Start times of this interviewer's BOOKED slots. */
    Set<Instant> bookedStarts(long interviewerId);

    /** Per interviewer: their BOOKED interviews starting in [from, to) (how busy they are, for the suggestion). */
    Map<Long, Integer> bookedCounts(Instant from, Instant to);

    /**
     * OPEN and not expired → BOOKED with this slot. False if the link was not open any more (used, closed by a
     * move, or expired).
     *
     * @throws com.hireline.core.scheduling.SlotTakenException if the interviewer is already booked at that time
     */
    boolean book(long bookingId, Slot slot);

    /**
     * Moves a booked time and records the change. Call in a transaction.
     *
     * @return false when the booking is no longer booked at {@code from} (changed or closed meanwhile)
     * @throws com.hireline.core.scheduling.SlotTakenException someone else holds {@code to} with this interviewer
     */
    boolean reschedule(long bookingId, Slot from, Slot to);

    /** Oldest first. */
    List<BookingChange> changes(long bookingId);

    /** Every change of the candidate's bookings, oldest first. */
    List<BookingChange> changesForCandidate(long candidateId);

    /** For a stage move ({@link Booking#closesOnMove}): closes the candidate's open link and frees a booked slot still ahead. */
    int closeForMove(long candidateId);
}
