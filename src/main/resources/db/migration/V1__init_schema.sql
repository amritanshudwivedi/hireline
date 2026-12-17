-- HireLine initial schema: the 7 core tables.
-- JSON columns are jsonb. Enum-like columns are text + CHECK, so values are readable in SQL
-- and new values only need a migration, not a type change.

-- The business goal, e.g. "Hire 20 people in Sales by March".
CREATE TABLE hiring_goal (
    id           bigserial    PRIMARY KEY,
    role         text         NOT NULL,
    target_hires integer      NOT NULL CHECK (target_hires > 0),
    deadline     date,
    raw_text     text         NOT NULL,          -- what the recruiter typed, kept for traceability
    created_at   timestamptz  NOT NULL DEFAULT now()
);

-- Versioned scoring criteria for a goal. The LLM drafts it; a recruiter approves it.
-- criteria: [{ "name": "...", "type": "MUST" | "NICE", "weight": 0..100 }]
CREATE TABLE role_profile (
    id           bigserial    PRIMARY KEY,
    goal_id      bigint       NOT NULL REFERENCES hiring_goal (id) ON DELETE CASCADE,
    version      integer      NOT NULL CHECK (version > 0),
    criteria     jsonb        NOT NULL,
    approved_by  text,                           -- null while still a draft
    approved_at  timestamptz,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (goal_id, version),
    CHECK ((approved_by IS NULL) = (approved_at IS NULL))
);

CREATE TABLE candidate (
    id           bigserial    PRIMARY KEY,
    goal_id      bigint       NOT NULL REFERENCES hiring_goal (id) ON DELETE CASCADE,
    name         text         NOT NULL,
    email        text,
    resume_file  text,                           -- stored file path / name
    resume_text  text,                           -- Tika output
    stage        text         NOT NULL DEFAULT 'APPLIED'
                 CHECK (stage IN ('APPLIED', 'SCREENED', 'AI_INTERVIEW', 'ROUND_2',
                                  'FINAL', 'OFFER', 'HIRED', 'REJECTED')),
    created_at   timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_candidate_goal_stage ON candidate (goal_id, stage);

-- Facts the LLM pulled from a resume, one row per criterion, each with a proof quote.
-- Saved once; scoring reuses them without new LLM calls.
CREATE TABLE resume_fact (
    id             bigserial    PRIMARY KEY,
    candidate_id   bigint       NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    criterion      text         NOT NULL,
    value          text,
    evidence_quote text,
    prompt_version text         NOT NULL,
    model          text         NOT NULL,
    created_at     timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_resume_fact_candidate ON resume_fact (candidate_id);

-- Code-computed score of a candidate against one role_profile version.
-- breakdown: per-criterion contribution, so every score is explainable.
CREATE TABLE resume_score (
    id              bigserial      PRIMARY KEY,
    candidate_id    bigint         NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    profile_version integer        NOT NULL,
    score           numeric(6, 2)  NOT NULL,
    breakdown       jsonb          NOT NULL,
    created_at      timestamptz    NOT NULL DEFAULT now(),
    UNIQUE (candidate_id, profile_version)
);

-- AI chat interview reached through a private link (token).
CREATE TABLE interview (
    id            bigserial    PRIMARY KEY,
    candidate_id  bigint       NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    token         text         NOT NULL UNIQUE,
    status        text         NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'FAILED')),
    transcript    jsonb        NOT NULL DEFAULT '[]'::jsonb,
    skill_scores  jsonb,                         -- [{ "skill", "score", "quote" }]
    summary       text,
    created_at    timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_interview_candidate ON interview (candidate_id);

-- Audit log: every stage move, who made it, and why. Append-only.
CREATE TABLE stage_event (
    id            bigserial    PRIMARY KEY,
    candidate_id  bigint       NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    from_stage    text,                          -- null for the first entry into the pipeline
    to_stage      text         NOT NULL,
    actor         text         NOT NULL CHECK (actor IN ('AI', 'RECRUITER')),
    reason        text         NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    CHECK (from_stage IS NULL OR from_stage IN ('APPLIED', 'SCREENED', 'AI_INTERVIEW', 'ROUND_2',
                                                'FINAL', 'OFFER', 'HIRED', 'REJECTED')),
    CHECK (to_stage IN ('APPLIED', 'SCREENED', 'AI_INTERVIEW', 'ROUND_2',
                        'FINAL', 'OFFER', 'HIRED', 'REJECTED'))
);
CREATE INDEX idx_stage_event_candidate ON stage_event (candidate_id, created_at);
