-- Public job page: candidates apply themselves.
-- source: UPLOAD (a recruiter uploaded the CV) or APPLIED (the candidate applied on the job page).
-- access_token: the private key in a candidate's "delete my data" link (122 random bits).
ALTER TABLE candidate
    ADD COLUMN source text NOT NULL DEFAULT 'UPLOAD' CHECK (source IN ('UPLOAD', 'APPLIED')),
    ADD COLUMN access_token text NOT NULL UNIQUE DEFAULT gen_random_uuid()::text;

-- One application per email per goal. Only for APPLIED: existing uploads may hold duplicates.
CREATE UNIQUE INDEX candidate_one_application_per_email
    ON candidate (goal_id, lower(email)) WHERE source = 'APPLIED';

-- The candidate is now an actor too ("Applied via job page").
ALTER TABLE stage_event DROP CONSTRAINT stage_event_actor_check;
ALTER TABLE stage_event ADD CONSTRAINT stage_event_actor_check CHECK (actor IN ('AI', 'RECRUITER', 'CANDIDATE'));
