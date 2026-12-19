package com.hireline.adapter.scheduling;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.hireline.app.scheduling.SchedulingSettings;
import com.hireline.core.port.SlotSource;
import com.hireline.core.scheduling.Slot;

/**
 * Made-up availability, the same on every run: one-hour slots on weekdays in working hours (IST), from the next
 * working day up to two weeks ahead, with about a third of them "busy" by a fixed pattern that differs per
 * interviewer and day. Stands in for a real calendar (future work).
 */
@Component
class SeededSlotSource implements SlotSource {

    private static final Duration SLOT = Duration.ofHours(1);

    private final SchedulingSettings settings;

    SeededSlotSource(SchedulingSettings settings) {
        this.settings = settings;
    }

    @Override
    public List<Slot> freeSlots(long interviewerId, Instant now) {
        LocalDate today = now.atZone(settings.zone()).toLocalDate();
        List<Slot> free = new ArrayList<>();
        for (int d = 1; d <= settings.daysAhead(); d++) {
            LocalDate day = today.plusDays(d);
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) {
                continue;
            }
            for (int hour = settings.dayStartHour(); hour + 1 <= settings.dayEndHour(); hour++) {
                if (hour == settings.lunchHour() || busy(interviewerId, day, hour)) {
                    continue;
                }
                ZonedDateTime start = day.atTime(hour, 0).atZone(settings.zone());
                free.add(new Slot(start.toInstant(), start.plus(SLOT).toInstant()));
            }
        }
        return free;
    }

    /** About one slot in three, fixed for an interviewer, day and hour. */
    static boolean busy(long interviewerId, LocalDate day, int hour) {
        return Math.floorMod(Objects.hash(interviewerId, day.toEpochDay(), hour), 3) == 0;
    }
}
