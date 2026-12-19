package com.hireline.core.scheduling;

import java.time.Instant;

import com.hireline.core.candidate.Stage;

/**
 * A candidate's link to book a human round with the interviewer picked for it, and the slot once booked.
 * Made by the move into that round; the next move closes it. The candidate cannot cancel or rebook (yet).
 *
 * @param forStage the round it is for
 * @param slot     the booked time; also kept on a CLOSED booking whose slot a move released
 */
public record Booking(long id, long candidateId, Stage forStage, long interviewerId, String token, Status status,
                      Instant expiresAt, Slot slot, Instant bookedAt, Instant closedAt, Instant createdAt) {

    /** What is stored. "Expired" is not: it is an OPEN link past expiresAt (see {@link #state}). */
    public enum Status {
        OPEN, BOOKED, CLOSED
    }

    /** What the pages show. */
    public enum State {
        /** The candidate can pick a time. */
        OPEN,
        BOOKED,
        /** The link ran out unused. */
        EXPIRED,
        /** A move closed the link before it was used. */
        CLOSED,
        /** Booked, then a move freed the slot before the interview. */
        RELEASED
    }

    public State state(Instant now) {
        return switch (status) {
            case OPEN -> now.isBefore(expiresAt) ? State.OPEN : State.EXPIRED;
            case BOOKED -> State.BOOKED;
            case CLOSED -> slot == null ? State.CLOSED : State.RELEASED;
        };
    }

    /** The candidate can book now: the link is open and they are still in the round it is for. */
    public boolean bookable(Instant now, Stage candidateStage) {
        return state(now) == State.OPEN && candidateStage == forStage;
    }

    /**
     * What a stage move does to it: an unused link closes, and a booked slot still ahead is freed for others
     * (the round it was for is over for this candidate). A booking whose time has passed stays as it was.
     */
    public boolean closesOnMove(Instant now) {
        return status == Status.OPEN || (status == Status.BOOKED && slot.start().isAfter(now));
    }
}
