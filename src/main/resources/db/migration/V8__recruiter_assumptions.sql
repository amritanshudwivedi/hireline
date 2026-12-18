-- The recruiter's corrections to the AI's assumptions, sent to the AI on a redraft.
-- Kept apart from ai_draft_assumptions so "AI assumed X, recruiter said Y" stays visible.
-- NULL until the recruiter corrects anything.
ALTER TABLE hiring_goal
    ADD COLUMN recruiter_assumptions jsonb;
