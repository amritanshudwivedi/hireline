-- Phase 7: the pipeline agent. A run reads a goal's forecast and options through fixed tools and proposes
-- actions; nothing happens until the recruiter approves one (design rule 3).

-- One row per run, with every tool call and its result (trace), for the audit.
CREATE TABLE agent_run (
    id              bigserial    PRIMARY KEY,
    goal_id         bigint       NOT NULL REFERENCES hiring_goal (id) ON DELETE CASCADE,
    status          text         NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING', 'DONE', 'FAILED')),
    steps           int          NOT NULL DEFAULT 0,
    stop_reason     text,
    summary         text,
    trace           jsonb        NOT NULL DEFAULT '[]',
    prompt_version  text,
    model           text,
    started_at      timestamptz  NOT NULL DEFAULT now(),
    finished_at     timestamptz
);
-- One run at a time per goal.
CREATE UNIQUE INDEX agent_run_one_running ON agent_run (goal_id) WHERE status = 'RUNNING';
CREATE INDEX idx_agent_run_goal ON agent_run (goal_id);

-- One row per proposal. "what" is written by code, "why" by the AI. The recruiter approves or dismisses it;
-- STALE means it no longer held when approved (the candidate moved, the suggestion went away), so nothing ran.
CREATE TABLE agent_action (
    id            bigserial    PRIMARY KEY,
    run_id        bigint       NOT NULL REFERENCES agent_run (id) ON DELETE CASCADE,
    goal_id       bigint       NOT NULL REFERENCES hiring_goal (id) ON DELETE CASCADE,
    kind          text         NOT NULL CHECK (kind IN ('RELAX_MUST_HAVE', 'INVITE_REMINDER')),
    criterion     text,
    candidate_id  bigint       REFERENCES candidate (id) ON DELETE CASCADE,
    what          text         NOT NULL,
    why           text         NOT NULL,
    status        text         NOT NULL DEFAULT 'PROPOSED'
                               CHECK (status IN ('PROPOSED', 'APPROVED', 'DISMISSED', 'STALE')),
    result        text,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    decided_at    timestamptz,
    CHECK ((kind = 'RELAX_MUST_HAVE') = (criterion IS NOT NULL)),
    CHECK ((kind = 'INVITE_REMINDER') = (candidate_id IS NOT NULL))
);
-- The same proposal is never waiting twice.
CREATE UNIQUE INDEX agent_action_one_waiting ON agent_action (goal_id, kind, coalesce(criterion, ''), coalesce(candidate_id, 0))
    WHERE status = 'PROPOSED';
CREATE INDEX idx_agent_action_goal ON agent_action (goal_id);
