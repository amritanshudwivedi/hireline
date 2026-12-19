-- Self-service booking: the candidate changes their booked time from the same link, and gets reminders to book.

-- Each time a candidate moved their booked time. Add-only, for the History and the limit on changes.
CREATE TABLE booking_change (
    id          bigserial    PRIMARY KEY,
    booking_id  bigint       NOT NULL REFERENCES interview_booking (id) ON DELETE CASCADE,
    from_start  timestamptz  NOT NULL,
    to_start    timestamptz  NOT NULL,
    changed_at  timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_booking_change_booking ON booking_change (booking_id);

-- Reminders to book, queued with the next-round email and cancelled when the candidate books or moves.
ALTER TABLE email_message DROP CONSTRAINT email_message_kind_check;
ALTER TABLE email_message ADD CONSTRAINT email_message_kind_check
    CHECK (kind IN ('THANK_YOU', 'INTERVIEW_INVITE', 'NEXT_ROUND', 'REJECTION', 'BOOKING_CONFIRMED', 'BOOKING_REMINDER'));
