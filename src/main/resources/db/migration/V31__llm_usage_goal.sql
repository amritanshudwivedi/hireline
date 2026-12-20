-- AI usage per goal: the goal a call was for. Goal-level calls (intake, profile drafts, the agent) set it directly;
-- a call about a candidate takes the candidate's goal when it is recorded, so it stays when the candidate deletes
-- their data. Earlier rows get it from their candidate (goal-level rows from before this have none).
ALTER TABLE llm_usage ADD COLUMN goal_id bigint REFERENCES hiring_goal (id) ON DELETE SET NULL;

UPDATE llm_usage u SET goal_id = c.goal_id FROM candidate c WHERE u.candidate_id = c.id;

CREATE INDEX llm_usage_goal ON llm_usage (goal_id);
