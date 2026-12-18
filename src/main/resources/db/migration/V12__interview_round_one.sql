-- Phase 4: AI role-play interview via a private link. The table exists since V1; it gains the
-- time limits, scoring status, the code's decision and the manipulation flag.
ALTER TABLE interview DROP CONSTRAINT interview_status_check;
ALTER TABLE interview ADD CONSTRAINT interview_status_check
    CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'EXPIRED'));

-- summary was text; it is now the AI's structured round-1 summary (strengths, concerns, recommendation).
ALTER TABLE interview ALTER COLUMN summary TYPE jsonb USING to_jsonb(summary);

ALTER TABLE interview
    ADD COLUMN rubric_version         text         NOT NULL,
    ADD COLUMN awaiting_buyer         boolean      NOT NULL DEFAULT false,
    ADD COLUMN expires_at             timestamptz  NOT NULL,
    ADD COLUMN started_at             timestamptz,
    ADD COLUMN completed_at           timestamptz,
    ADD COLUMN scoring_status         text CHECK (scoring_status IN ('SCORING', 'DONE', 'FAILED')),
    ADD COLUMN scoring_error          text,
    ADD COLUMN decision               text CHECK (decision IN ('ADVANCE', 'BORDERLINE', 'REJECT')),
    ADD COLUMN decision_reasons       jsonb,
    ADD COLUMN manipulation_suspected boolean      NOT NULL DEFAULT false,
    ADD COLUMN manipulation_note      text,
    ADD COLUMN prompt_version         text,          -- of the scoring call
    ADD COLUMN model                  text;

-- One open interview per candidate.
CREATE UNIQUE INDEX interview_one_open_per_candidate
    ON interview (candidate_id) WHERE status IN ('PENDING', 'IN_PROGRESS');

-- The interview invite email.
ALTER TABLE email_message ADD CONSTRAINT email_message_kind_check CHECK (kind IN ('THANK_YOU', 'INTERVIEW_INVITE'));
