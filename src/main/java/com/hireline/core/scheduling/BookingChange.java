package com.hireline.core.scheduling;

import java.time.Instant;

/** The candidate moved their booked time from one start to another. */
public record BookingChange(long bookingId, Instant fromStart, Instant toStart, Instant changedAt) {
}
