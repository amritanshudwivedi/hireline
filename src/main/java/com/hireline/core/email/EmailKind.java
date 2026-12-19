package com.hireline.core.email;

/** Each kind has a template file: email/<kind in lower-kebab-case>.txt. */
public enum EmailKind {
    THANK_YOU,
    INTERVIEW_INVITE,
    NEXT_ROUND,
    REJECTION,
    /** The candidate booked a human round (step 8). For that round: a move cancels it if it has not gone yet. */
    BOOKING_CONFIRMED,
    /** Book a time: queued with the next-round email, cancelled when the candidate books or moves. */
    BOOKING_REMINDER,
    /**
     * To the interviewer, not the candidate: a candidate booked (or moved) a time with them, with the link to their
     * own page. For that round, like the confirmation: a move cancels it if it has not gone yet.
     */
    INTERVIEWER_BOOKING;

    /** Sent because the candidate entered a stage; only valid while they are still there. */
    public boolean isStageEmail() {
        return this != THANK_YOU;
    }

    public String templateName() {
        return name().toLowerCase().replace('_', '-');
    }
}
