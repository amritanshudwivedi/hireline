-- Hiring manager shortlisting through a chat: a private link per goal (no login, like the interviewer's page), the
-- chat's turns, and the manager's decisions (the AI proposes, the manager confirms; nothing moves a stage).
ALTER TABLE hiring_goal ADD COLUMN manager_token text NOT NULL UNIQUE DEFAULT replace(gen_random_uuid()::text, '-', '');

-- One message from the manager and the assistant's answer to it.
CREATE TABLE manager_turn (
    id             bigserial PRIMARY KEY,
    goal_id        bigint      NOT NULL REFERENCES hiring_goal (id) ON DELETE CASCADE,
    message        text        NOT NULL,
    status         text        NOT NULL CHECK (status IN ('ANSWERING', 'DONE', 'FAILED')),
    answer         text,
    error          text,
    trace          jsonb,
    -- Everyone whose data the tools returned in this turn: "delete my data" clears the turn (erasure means erasure).
    candidate_ids  bigint[]    NOT NULL DEFAULT '{}',
    prompt_version text,
    model          text,
    created_at     timestamptz NOT NULL DEFAULT now(),
    answered_at    timestamptz
);
CREATE INDEX manager_turn_goal ON manager_turn (goal_id, id);
-- One answer at a time per goal: a second message waits for the first.
CREATE UNIQUE INDEX manager_turn_one_answering ON manager_turn (goal_id) WHERE status = 'ANSWERING';

-- A shortlist or pass: PROPOSED by the assistant, CONFIRMED or DISMISSED by the manager, STALE when the candidate
-- moved on before they confirmed. The reason is the manager's (their words, checked; they edit it on confirming).
CREATE TABLE manager_decision (
    id           bigserial PRIMARY KEY,
    goal_id      bigint      NOT NULL REFERENCES hiring_goal (id) ON DELETE CASCADE,
    candidate_id bigint      NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    turn_id      bigint      REFERENCES manager_turn (id) ON DELETE SET NULL,
    decision     text        NOT NULL CHECK (decision IN ('SHORTLIST', 'PASS')),
    reason       text,
    status       text        NOT NULL CHECK (status IN ('PROPOSED', 'CONFIRMED', 'DISMISSED', 'STALE')),
    -- The stage the candidate was in when it was proposed: a move before the manager confirms makes it STALE.
    for_stage    text        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    decided_at   timestamptz
);
CREATE INDEX manager_decision_candidate ON manager_decision (candidate_id, id);
-- One proposal waits per candidate at a time: never a shortlist and a pass side by side.
CREATE UNIQUE INDEX manager_decision_one_proposed ON manager_decision (candidate_id) WHERE status = 'PROPOSED';

ALTER TABLE email_message DROP CONSTRAINT email_message_kind_check;
ALTER TABLE email_message ADD CONSTRAINT email_message_kind_check
    CHECK (kind IN ('THANK_YOU', 'INTERVIEW_INVITE', 'NEXT_ROUND', 'REJECTION', 'BOOKING_CONFIRMED', 'BOOKING_REMINDER',
                    'INTERVIEWER_BOOKING', 'RECRUITER_QUESTION', 'RECRUITER_REPLY', 'MANAGER_DECISION'));
