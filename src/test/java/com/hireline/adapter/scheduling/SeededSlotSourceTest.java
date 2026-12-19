package com.hireline.adapter.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hireline.app.scheduling.SchedulingSettings;
import com.hireline.core.scheduling.Slot;

class SeededSlotSourceTest {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    /** Friday 18 Dec 2026, 16:00 IST. */
    static final Instant FRIDAY = ZonedDateTime.of(2026, 12, 18, 16, 0, 0, 0, IST).toInstant();

    final SeededSlotSource source = new SeededSlotSource(new SchedulingSettings(IST, 14, 10, 18, 13));

    @Test
    void oneHourSlotsOnWeekdaysInWorkingHoursFromTheNextWorkingDayForTwoWeeks() {
        List<Slot> free = source.freeSlots(1, FRIDAY);

        assertThat(free).isNotEmpty().allSatisfy(slot -> {
            ZonedDateTime start = slot.start().atZone(IST);
            assertThat(start.getDayOfWeek()).isNotIn(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
            assertThat(start.getHour()).isBetween(10, 17).isNotEqualTo(13);
            assertThat(start.getMinute()).isZero();
            assertThat(slot.end()).isEqualTo(slot.start().plusSeconds(3600));
        });
        LocalDate first = free.getFirst().start().atZone(IST).toLocalDate();
        LocalDate last = free.getLast().start().atZone(IST).toLocalDate();
        assertThat(first).isEqualTo(LocalDate.of(2026, 12, 21)); // Monday: nothing today or at the weekend
        assertThat(last).isBeforeOrEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(free).isSortedAccordingTo((a, b) -> a.start().compareTo(b.start()));
    }

    @Test
    void theSameOnEveryRunDifferentPerInterviewerAndAboutAThirdBusy() {
        assertThat(source.freeSlots(1, FRIDAY)).isEqualTo(source.freeSlots(1, FRIDAY));
        assertThat(source.freeSlots(1, FRIDAY)).isNotEqualTo(source.freeSlots(2, FRIDAY));
        // 10 weekdays × 7 working hours = 70 slots before the busy ones are taken out
        assertThat(source.freeSlots(1, FRIDAY).size()).isBetween(35, 56);
    }
}
