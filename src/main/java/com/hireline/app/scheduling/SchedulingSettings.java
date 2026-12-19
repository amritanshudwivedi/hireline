package com.hireline.app.scheduling;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Interviewers' working time (application.yml, hireline.scheduling). The booking link's lifetime is the
 * interview invite's (hireline.interview.link-valid-for): same rules for both private links.
 *
 * @param zone          where the interviewers work; pages and emails show times here (IST)
 * @param daysAhead     the booking window: from the next working day up to this many days from today
 * @param dayStartHour  first slot of the day starts at this hour
 * @param dayEndHour    last slot of the day ends at this hour
 * @param lunchHour     no slot starts at this hour
 * @param changesCloseBefore  the candidate can move a booked time until this long before the interview
 * @param maxChanges          how many times the candidate can move it
 * @param remindersBeforeExpiry when to remind a candidate who has not booked, counted back from the link's expiry
 */
@ConfigurationProperties("hireline.scheduling")
public record SchedulingSettings(ZoneId zone, int daysAhead, int dayStartHour, int dayEndHour, int lunchHour,
                                 Duration changesCloseBefore, int maxChanges, List<Duration> remindersBeforeExpiry) {

    @ConstructorBinding
    public SchedulingSettings {
        remindersBeforeExpiry = remindersBeforeExpiry == null ? List.of() : List.copyOf(remindersBeforeExpiry);
    }

    /** The working-time part only (for tests of the slot source). */
    public SchedulingSettings(ZoneId zone, int daysAhead, int dayStartHour, int dayEndHour, int lunchHour) {
        this(zone, daysAhead, dayStartHour, dayEndHour, lunchHour, Duration.ofHours(24), 2, List.of());
    }
}
