-- Step 8: the candidate books their human round with the interviewer picked for it (mocked availability).
-- One row per booking link: created by a move into a human round, BOOKED when the candidate picks a slot,
-- CLOSED by the next move (an unused link, or a booked slot still in the future, which frees it).
-- An OPEN link past expires_at is expired; that is worked out on reading, not stored.
CREATE TABLE interview_booking (
    id             bigserial    PRIMARY KEY,
    candidate_id   bigint       NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    for_stage      text         NOT NULL CHECK (for_stage IN ('ROUND_2', 'ROUND_3', 'ROUND_4', 'ROUND_5', 'ROUND_6',
                                                              'ROUND_7')),
    interviewer_id bigint       NOT NULL REFERENCES interviewer (id),
    token          text         NOT NULL UNIQUE,
    status         text         NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'BOOKED', 'CLOSED')),
    expires_at     timestamptz  NOT NULL,
    slot_start     timestamptz,
    slot_end       timestamptz,
    booked_at      timestamptz,
    closed_at      timestamptz,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    CHECK ((slot_start IS NULL) = (slot_end IS NULL)),
    CHECK ((slot_start IS NULL) = (booked_at IS NULL)),
    CHECK (status <> 'BOOKED' OR slot_start IS NOT NULL)
);

-- No double booking: one BOOKED row per interviewer and start time. A closed booking frees its slot.
CREATE UNIQUE INDEX interview_booking_slot_taken ON interview_booking (interviewer_id, slot_start)
    WHERE status = 'BOOKED';
-- One open link per candidate: every move closes the old one before a new one is made.
CREATE UNIQUE INDEX interview_booking_one_open ON interview_booking (candidate_id) WHERE status = 'OPEN';
CREATE INDEX idx_interview_booking_candidate ON interview_booking (candidate_id);

ALTER TABLE email_message DROP CONSTRAINT email_message_kind_check;
ALTER TABLE email_message ADD CONSTRAINT email_message_kind_check
    CHECK (kind IN ('THANK_YOU', 'INTERVIEW_INVITE', 'NEXT_ROUND', 'REJECTION', 'BOOKING_CONFIRMED'));
