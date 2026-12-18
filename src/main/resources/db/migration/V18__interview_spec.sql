-- Step 5c: each role profile version carries its own AI interview spec, drafted by the AI with the criteria
-- and round plan, edited and approved with them. NULL on versions from before 5c: code then uses the
-- built-in default spec (hireline.interview.rubric-version), so approved versions are never rewritten.
ALTER TABLE role_profile ADD COLUMN interview_spec jsonb;
