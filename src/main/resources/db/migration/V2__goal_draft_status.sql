-- Phase 2: a goal starts as plain words; the AI fills in role / target / deadline in the background.

-- Unknown until the AI has read the goal text, so nullable while drafting.
ALTER TABLE hiring_goal
    ALTER COLUMN role DROP NOT NULL,
    ALTER COLUMN target_hires DROP NOT NULL,
    ADD COLUMN draft_status text NOT NULL DEFAULT 'DRAFTING'
        CHECK (draft_status IN ('DRAFTING', 'READY', 'FAILED')),
    ADD COLUMN draft_error text;

-- Once drafted, the goal must have its details.
ALTER TABLE hiring_goal
    ADD CONSTRAINT hiring_goal_ready_has_details
        CHECK (draft_status <> 'READY' OR (role IS NOT NULL AND target_hires IS NOT NULL));

-- Traceability (design rule 7): which prompt version and model produced the AI draft
-- this profile version descends from.
ALTER TABLE role_profile
    ADD COLUMN prompt_version text,
    ADD COLUMN model text;

-- At most one editable (unapproved) version per goal. Approved versions are never changed.
CREATE UNIQUE INDEX role_profile_one_draft_per_goal ON role_profile (goal_id) WHERE approved_at IS NULL;
