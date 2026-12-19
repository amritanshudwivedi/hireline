package com.hireline.core.scheduling;

import java.time.Instant;

import com.hireline.core.candidate.Stage;

/**
 * Where a candidate is inside a human round (Round 2 and later), worked out from the round's booking and whether
 * interviewer feedback is saved. Not a stage: StageRules and the stage list do not know about it.
 */
public enum RoundStatus {

    /** The booking link is open and no time is picked yet. */
    WAITING_TO_BOOK,
    /** The booking link ran out before a time was picked. */
    LINK_EXPIRED,
    /** A time is booked and the interview has not ended yet. */
    BOOKED,
    /** The interview time has passed (or there is no booking) and no feedback is saved. */
    WAITING_FOR_FEEDBACK,
    /** Feedback is saved: the recruiter can decide. */
    FEEDBACK_IN;

    /**
     * @param booking     the newest booking of the candidate, or null
     * @param feedbackIn  whether feedback for this round is saved
     * @return null when {@code stage} is not a human round
     */
    public static RoundStatus of(Stage stage, Booking booking, boolean feedbackIn, Instant now) {
        if (!isHumanRound(stage)) {
            return null;
        }
        if (feedbackIn) {
            return FEEDBACK_IN;
        }
        if (booking == null || booking.forStage() != stage) {
            return WAITING_FOR_FEEDBACK;
        }
        return switch (booking.state(now)) {
            case OPEN -> WAITING_TO_BOOK;
            case EXPIRED -> LINK_EXPIRED;
            case BOOKED -> now.isBefore(booking.slot().end()) ? BOOKED : WAITING_FOR_FEEDBACK;
            case CLOSED, RELEASED -> WAITING_FOR_FEEDBACK;
        };
    }

    /** Round 1 is always the AI interview; every later round is run by a person. */
    public static boolean isHumanRound(Stage stage) {
        return stage != null && stage.isRound() && stage.roundNumber() >= 2;
    }
}
