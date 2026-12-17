-- These columns describe the AI's background drafting job, not whether a recruiter approved anything
-- (approval lives on role_profile). Make that clear in the names, and use DONE instead of READY,
-- which read like "ready to approve".
ALTER TABLE hiring_goal RENAME COLUMN draft_status TO ai_draft_status;
ALTER TABLE hiring_goal RENAME COLUMN draft_error TO ai_draft_error;
ALTER TABLE hiring_goal RENAME COLUMN draft_assumptions TO ai_draft_assumptions;

ALTER TABLE hiring_goal DROP CONSTRAINT hiring_goal_draft_status_check;
ALTER TABLE hiring_goal DROP CONSTRAINT hiring_goal_ready_has_details;

UPDATE hiring_goal SET ai_draft_status = 'DONE' WHERE ai_draft_status = 'READY';

ALTER TABLE hiring_goal
    ADD CONSTRAINT hiring_goal_ai_draft_status_check
        CHECK (ai_draft_status IN ('DRAFTING', 'DONE', 'FAILED')),
    ADD CONSTRAINT hiring_goal_ai_draft_done_has_details
        CHECK (ai_draft_status <> 'DONE' OR (role IS NOT NULL AND target_hires IS NOT NULL));
