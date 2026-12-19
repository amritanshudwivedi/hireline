-- Company context (step 11): documents about the hiring company, its sales department and the team the hires join.
-- Add-only: replacing a document adds a new version; the newest of each kind is the one used.
CREATE TABLE company_doc (
    id         bigserial PRIMARY KEY,
    kind       text        NOT NULL CHECK (kind IN ('COMPANY', 'DEPARTMENT', 'TEAM')),
    version    int         NOT NULL,
    title      text        NOT NULL,
    body       text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (kind, version)
);

-- Which document versions a profile draft was written from (audit), e.g. {"COMPANY": 1, "TEAM": 2}.
ALTER TABLE role_profile ADD COLUMN context_docs jsonb;

-- Candidate Q&A (step 11): questions a candidate asked about the job, answered only from approved sources.
CREATE TABLE candidate_question (
    id             bigserial PRIMARY KEY,
    candidate_id   bigint      NOT NULL REFERENCES candidate (id) ON DELETE CASCADE,
    question       text        NOT NULL,
    status         text        NOT NULL CHECK (status IN ('ANSWERING', 'ANSWERED', 'FOR_RECRUITER', 'RECRUITER_REPLIED')),
    answer         text,
    sources        jsonb,
    reason         text,
    prompt_version text,
    model          text,
    created_at     timestamptz NOT NULL DEFAULT now(),
    answered_at    timestamptz
);
CREATE INDEX candidate_question_candidate ON candidate_question (candidate_id);
-- One question being answered per candidate: two sends at once cannot both be saved (and so neither can pass the
-- limit of 20 together).
CREATE UNIQUE INDEX candidate_question_one_answering ON candidate_question (candidate_id) WHERE status = 'ANSWERING';
