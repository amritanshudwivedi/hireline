package com.hireline.core.goal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class ApplicationsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    @Test
    void openWithNoEndDateAcceptsAnyDay() {
        assertThat(new Applications(true, null, null, null).acceptingOn(TODAY)).isTrue();
    }

    @Test
    void lastDayToApplyIsIncluded() {
        Applications untilToday = new Applications(true, TODAY, "Alex", null);
        assertThat(untilToday.acceptingOn(TODAY)).isTrue();
        assertThat(untilToday.acceptingOn(TODAY.plusDays(1))).isFalse();
    }

    @Test
    void closedByRecruiterIgnoresTheDate() {
        assertThat(new Applications(false, TODAY.plusDays(30), "Alex", null).acceptingOn(TODAY)).isFalse();
    }
}
