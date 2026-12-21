package com.hireline.core.port;

import java.time.Duration;

/**
 * What only the demo reset needs from the database: emptying it, and backdating the rows it wrote through the
 * other ports, so the pipeline has a believable history. Times are "this long ago" by the database clock,
 * the same clock that decides when an email is due or a link expires.
 */
public interface DemoDatabase {

    /**
     * Empties every app table. Keeps the Flyway history and the interviewers. Ids keep counting up, so work
     * still running on the old rows (an interview scored in the background) can never write to a new one.
     */
    void emptyAppTables();

    /** The goal's creation, and its role profiles' creation and approval. */
    void backdateGoal(long goalId, Duration ago);

    void backdateCandidate(long candidateId, Duration ago);

    /** The candidate's newest stage event. */
    void backdateLatestStageEvent(long candidateId, Duration ago);

    /** The candidate's newest round feedback. */
    void backdateLatestFeedback(long candidateId, Duration ago);

    /**
     * The interview's creation, and from it its expiry (created + validFor) and, where set, its start
     * (an hour after creation) and completion (20 minutes after the start).
     */
    void backdateInterview(long interviewId, Duration ago, Duration validFor);

    /** The booking link's creation and from it its expiry (created + validFor) and, where booked, booking (a day later). */
    void backdateBooking(long bookingId, Duration ago, Duration validFor);

    /**
     * The candidate's emails still waiting in the outbox, as sent this long ago (to their own address): the demo
     * shows the emails each step would have sent, and none of them is ever handed to the sender.
     */
    void markEmailsSent(long candidateId, Duration ago);
}
