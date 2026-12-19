package com.hireline.core.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.hireline.core.candidate.Stage;

class BookingTest {

    static final Instant NOW = Instant.parse("2026-12-21T06:00:00Z");
    static final Slot TOMORROW = new Slot(NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(1)).plus(Duration.ofHours(1)));
    static final Slot YESTERDAY = new Slot(NOW.minus(Duration.ofDays(1)), NOW.minus(Duration.ofDays(1)).plus(Duration.ofHours(1)));

    @Test
    void anOpenLinkIsBookableOnlyBeforeItExpiresAndWhileTheCandidateIsInItsRound() {
        Booking link = booking(Booking.Status.OPEN, NOW.plus(Duration.ofDays(7)), null);
        assertThat(link.state(NOW)).isEqualTo(Booking.State.OPEN);
        assertThat(link.bookable(NOW, Stage.ROUND_2)).isTrue();
        assertThat(link.bookable(NOW, Stage.REJECTED)).isFalse();

        Booking expired = booking(Booking.Status.OPEN, NOW, null);
        assertThat(expired.state(NOW)).isEqualTo(Booking.State.EXPIRED);
        assertThat(expired.bookable(NOW, Stage.ROUND_2)).isFalse();
    }

    @Test
    void aBookedOrClosedLinkCannotBeBookedAgain() {
        assertThat(booking(Booking.Status.BOOKED, NOW.plus(Duration.ofDays(7)), TOMORROW).bookable(NOW, Stage.ROUND_2)).isFalse();
        assertThat(booking(Booking.Status.CLOSED, NOW.plus(Duration.ofDays(7)), null).state(NOW)).isEqualTo(Booking.State.CLOSED);
        assertThat(booking(Booking.Status.CLOSED, NOW.plus(Duration.ofDays(7)), TOMORROW).state(NOW))
                .isEqualTo(Booking.State.RELEASED);
    }

    @Test
    void aMoveClosesAnUnusedLinkAndFreesASlotStillAheadButKeepsAPastOne() {
        assertThat(booking(Booking.Status.OPEN, NOW.plus(Duration.ofDays(7)), null).closesOnMove(NOW)).isTrue();
        assertThat(booking(Booking.Status.BOOKED, NOW.plus(Duration.ofDays(7)), TOMORROW).closesOnMove(NOW)).isTrue();
        assertThat(booking(Booking.Status.BOOKED, NOW.plus(Duration.ofDays(7)), YESTERDAY).closesOnMove(NOW)).isFalse();
        assertThat(booking(Booking.Status.CLOSED, NOW.plus(Duration.ofDays(7)), null).closesOnMove(NOW)).isFalse();
    }

    @Test
    void timesReadInIndianStandardTime() {
        assertThat(new Slot(Instant.parse("2026-12-22T05:30:00Z"), Instant.parse("2026-12-22T06:30:00Z"))
                .label(java.time.ZoneId.of("Asia/Kolkata"))).isEqualTo("Tue 22 Dec 2026, 11:00 IST");
    }

    @Test
    void aBookedTimeCanBeMovedUntil24HoursBeforeAndAtMostTwice() {
        Duration closes = Duration.ofHours(24);
        Slot inTwoDays = new Slot(NOW.plus(Duration.ofDays(2)), NOW.plus(Duration.ofDays(2)).plus(Duration.ofHours(1)));
        Booking booked = booking(Booking.Status.BOOKED, NOW.plus(Duration.ofDays(7)), inTwoDays);
        assertThat(booked.change(NOW, Stage.ROUND_2, 0, closes, 2)).isEqualTo(Booking.Change.ALLOWED);
        assertThat(booked.change(NOW, Stage.ROUND_2, 1, closes, 2)).isEqualTo(Booking.Change.ALLOWED);
        assertThat(booked.change(NOW, Stage.ROUND_2, 2, closes, 2)).isEqualTo(Booking.Change.NO_CHANGES_LEFT);
        // Exactly 24 hours before is too late; a moment earlier is fine.
        Instant cutoff = inTwoDays.start().minus(closes);
        assertThat(booked.change(cutoff, Stage.ROUND_2, 0, closes, 2)).isEqualTo(Booking.Change.TOO_LATE);
        assertThat(booked.change(cutoff.minusSeconds(1), Stage.ROUND_2, 0, closes, 2)).isEqualTo(Booking.Change.ALLOWED);
        // Too late wins over "no changes left": the page says the more useful thing.
        assertThat(booked.change(cutoff, Stage.ROUND_2, 2, closes, 2)).isEqualTo(Booking.Change.TOO_LATE);

        assertThat(booked.change(NOW, Stage.ROUND_3, 0, closes, 2)).isEqualTo(Booking.Change.NOT_BOOKED);
        assertThat(booking(Booking.Status.OPEN, NOW.plus(Duration.ofDays(7)), null).change(NOW, Stage.ROUND_2, 0, closes, 2))
                .isEqualTo(Booking.Change.NOT_BOOKED);
        assertThat(booking(Booking.Status.CLOSED, NOW.plus(Duration.ofDays(7)), inTwoDays).change(NOW, Stage.ROUND_2, 0, closes, 2))
                .isEqualTo(Booking.Change.NOT_BOOKED);
    }

    private static Booking booking(Booking.Status status, Instant expiresAt, Slot slot) {
        return new Booking(1, 2, Stage.ROUND_2, 3, "t", status, expiresAt, slot, slot == null ? null : NOW, null, NOW);
    }
}
