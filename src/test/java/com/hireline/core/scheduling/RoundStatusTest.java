package com.hireline.core.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.hireline.core.candidate.Stage;

class RoundStatusTest {

    private final Instant now = Instant.parse("2026-12-19T06:00:00Z");

    @Test
    void onlyHumanRoundsHaveAStatus() {
        assertThat(RoundStatus.of(Stage.SCREENED, null, false, now)).isNull();
        assertThat(RoundStatus.of(Stage.ROUND_1, null, false, now)).isNull();
        assertThat(RoundStatus.of(Stage.OFFER, null, true, now)).isNull();
        assertThat(RoundStatus.of(Stage.ROUND_2, null, false, now)).isEqualTo(RoundStatus.WAITING_FOR_FEEDBACK);
    }

    @Test
    void itFollowsTheBookingUntilFeedbackIsIn() {
        assertThat(RoundStatus.of(Stage.ROUND_2, open(now.plus(Duration.ofDays(3))), false, now))
                .isEqualTo(RoundStatus.WAITING_TO_BOOK);
        assertThat(RoundStatus.of(Stage.ROUND_2, open(now.minusSeconds(1)), false, now))
                .isEqualTo(RoundStatus.LINK_EXPIRED);
        assertThat(RoundStatus.of(Stage.ROUND_2, booked(now.plus(Duration.ofHours(2))), false, now))
                .isEqualTo(RoundStatus.BOOKED);
        // During the interview it is still "booked"; once its hour is over, it waits for feedback.
        assertThat(RoundStatus.of(Stage.ROUND_2, booked(now.minus(Duration.ofMinutes(30))), false, now))
                .isEqualTo(RoundStatus.BOOKED);
        assertThat(RoundStatus.of(Stage.ROUND_2, booked(now.minus(Duration.ofHours(2))), false, now))
                .isEqualTo(RoundStatus.WAITING_FOR_FEEDBACK);
        assertThat(RoundStatus.of(Stage.ROUND_2, booked(now.plus(Duration.ofHours(2))), true, now))
                .isEqualTo(RoundStatus.FEEDBACK_IN);
    }

    @Test
    void aBookingForAnotherRoundDoesNotCount() {
        assertThat(RoundStatus.of(Stage.ROUND_3, booked(now.plus(Duration.ofHours(2))), false, now))
                .isEqualTo(RoundStatus.WAITING_FOR_FEEDBACK);
    }

    private static Booking open(Instant expiresAt) {
        return new Booking(1, 1, Stage.ROUND_2, 1, "t", Booking.Status.OPEN, expiresAt, null, null, null, expiresAt);
    }

    private static Booking booked(Instant start) {
        return new Booking(1, 1, Stage.ROUND_2, 1, "t", Booking.Status.BOOKED, start.plus(Duration.ofDays(7)),
                new Slot(start, start.plus(Duration.ofHours(1))), start.minus(Duration.ofDays(1)), null, start);
    }
}
