package com.hireline.app.scheduling;

import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Interviewers' working time (application.yml, hireline.scheduling). The booking link's lifetime is the
 * interview invite's (hireline.interview.link-valid-for): same rules for both private links.
 *
 * @param zone          where the interviewers work; pages and emails show times here (IST)
 * @param daysAhead     the booking window: from the next working day up to this many days from today
 * @param dayStartHour  first slot of the day starts at this hour
 * @param dayEndHour    last slot of the day ends at this hour
 * @param lunchHour     no slot starts at this hour
 */
@ConfigurationProperties("hireline.scheduling")
public record SchedulingSettings(ZoneId zone, int daysAhead, int dayStartHour, int dayEndHour, int lunchHour) {
}
