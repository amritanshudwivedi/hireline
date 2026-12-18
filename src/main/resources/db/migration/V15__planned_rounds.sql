-- How many interview rounds the recruiter asked for when creating the goal (3 to 7, default 3).
-- The AI drafts exactly that many; the recruiter can still change the plan before approving it.
ALTER TABLE hiring_goal
    ADD COLUMN planned_rounds int NOT NULL DEFAULT 3 CHECK (planned_rounds BETWEEN 3 AND 7);
