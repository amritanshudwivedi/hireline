-- Interviewer feedback on a human round, saved on its own (not with a move), so the candidate page can show
-- "waiting for feedback" and then "feedback in, ready to decide". Entered by the recruiter for the interviewer
-- (there is no interviewer login); internal, never shown to the candidate. Add-only: the newest is the current one.
CREATE TABLE round_feedback (
    id              bigserial    PRIMARY KEY,
    candidate_id    bigint       NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    for_stage       text         NOT NULL CHECK (for_stage IN ('ROUND_2', 'ROUND_3', 'ROUND_4', 'ROUND_5', 'ROUND_6',
                                                               'ROUND_7')),
    interviewer_id  bigint       REFERENCES interviewer (id),
    feedback        text         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_round_feedback_candidate ON round_feedback (candidate_id);
