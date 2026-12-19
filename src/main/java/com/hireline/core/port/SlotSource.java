package com.hireline.core.port;

import java.time.Instant;
import java.util.List;

import com.hireline.core.scheduling.Slot;

/**
 * Where interviewers' free time comes from. Step 8 uses seeded, made-up availability; a real calendar
 * adapter is future work. Bookings made in HireLine are not subtracted here: the caller does that.
 */
public interface SlotSource {

    /** The interviewer's free slots in the booking window that starts after {@code now}, earliest first. */
    List<Slot> freeSlots(long interviewerId, Instant now);
}
