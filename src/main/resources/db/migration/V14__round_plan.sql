-- Phase 5a: the rounds after screening, drafted with the role profile and approved with it.
-- [{ "name": "...", "owner": "AI" | "HUMAN", "ownerRole": "...", "checks": "..." }], 3 to 5 rounds.
-- Rows approved before this stay NULL: approved versions never change, and code uses the default plan for them.
ALTER TABLE role_profile ADD COLUMN round_plan jsonb;
