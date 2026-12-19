package com.hireline.app.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class BookInterviewTest {

    private static final Instant NOW = Instant.parse("2026-12-21T06:00:00Z");
    private static final Duration DAY = Duration.ofHours(24);

    @Test
    void theConfirmationCarriesTheChangeLinkOnlyWhileAChangeIsPossible() {
        Instant inTwoDays = NOW.plus(Duration.ofDays(2));
        assertThat(BookInterview.changeLine(inTwoDays, NOW, 2, DAY, "http://x/book/t"))
                .isEqualTo("Need another time? Change it here until 24 hours before the interview (2 changes left): http://x/book/t");
        assertThat(BookInterview.changeLine(inTwoDays, NOW, 1, DAY, "http://x/book/t")).contains("(one more change left)");
        // No change left, or booked for a time already within 24 hours: reply instead.
        assertThat(BookInterview.changeLine(inTwoDays, NOW, 0, DAY, "http://x/book/t"))
                .startsWith("This time can no longer be changed online").doesNotContain("/book/");
        assertThat(BookInterview.changeLine(NOW.plus(Duration.ofHours(20)), NOW, 2, DAY, "http://x/book/t"))
                .startsWith("This time can no longer be changed online");
    }
}
