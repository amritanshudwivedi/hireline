-- What the AI had to assume when reading the goal text (e.g. "no region given").
-- Shown to the recruiter on review, so gaps are never filled silently.
ALTER TABLE hiring_goal
    ADD COLUMN draft_assumptions jsonb NOT NULL DEFAULT '[]'::jsonb;
