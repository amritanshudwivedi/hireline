package com.hireline.core.scheduling;

/** Someone else booked this interviewer at this time first (the database's unique index said so). */
public class SlotTakenException extends RuntimeException {

    public SlotTakenException() {
        super("Just booked by someone else. Pick another time.");
    }
}
