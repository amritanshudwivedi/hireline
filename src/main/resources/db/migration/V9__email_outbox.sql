-- Outbox for candidate emails (design rule 11). A background sender delivers rows that are due,
-- so an email can be delayed, cancelled before it goes, retried, and shown on the candidate page.
CREATE TABLE email_message (
    id            bigserial    PRIMARY KEY,
    candidate_id  bigint       NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    kind          text         NOT NULL,
    to_address    text         NOT NULL,           -- the candidate
    subject       text         NOT NULL,
    body          text         NOT NULL,
    status        text         NOT NULL DEFAULT 'QUEUED'
                  CHECK (status IN ('QUEUED', 'SENT', 'CANCELLED', 'FAILED')),
    send_after    timestamptz  NOT NULL DEFAULT now(),
    attempts      integer      NOT NULL DEFAULT 0,
    last_error    text,
    delivered_to  text,                            -- differs from to_address when MAIL_REDIRECT_TO is set
    sent_at       timestamptz,
    created_at    timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_email_message_due ON email_message (send_after) WHERE status = 'QUEUED';
CREATE INDEX idx_email_message_candidate ON email_message (candidate_id);
