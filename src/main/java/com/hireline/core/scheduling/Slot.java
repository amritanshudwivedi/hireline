package com.hireline.core.scheduling;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** A time an interviewer is free for one interview. */
public record Slot(Instant start, Instant end) {

    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm z", Locale.ENGLISH);

    /** e.g. "Tue 23 Dec 2026, 11:00 IST", in the zone the interviewers work in. */
    public String label(ZoneId zone) {
        return label(start, zone);
    }

    /** Any time in the same words, e.g. a link's expiry. */
    public static String label(Instant at, ZoneId zone) {
        return LABEL.format(at.atZone(zone));
    }
}
