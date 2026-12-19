-- AI intake: before drafting, the AI asks the hiring manager up to 5 questions (ASKING while it writes them,
-- QUESTIONS while it waits for the answers). The questions and answers are kept on the goal and copied onto
-- each profile version drafted from them. The draft also writes a job description for the public job page.
ALTER TABLE hiring_goal DROP CONSTRAINT hiring_goal_ai_draft_status_check;
ALTER TABLE hiring_goal ADD CONSTRAINT hiring_goal_ai_draft_status_check
    CHECK (ai_draft_status IN ('ASKING', 'QUESTIONS', 'DRAFTING', 'DONE', 'FAILED'));
ALTER TABLE hiring_goal ADD COLUMN intake jsonb;

ALTER TABLE role_profile ADD COLUMN job_description jsonb;
ALTER TABLE role_profile ADD COLUMN intake jsonb;
