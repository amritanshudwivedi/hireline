-- The AI intake became a chat (one question at a time). A goal still waiting for answers to the old
-- all-at-once questions (more than one unanswered) would show only the last one as answerable: ask again
-- as a chat instead. Nothing is lost: none of those questions was answered yet. ResumeIntake asks on startup.
UPDATE hiring_goal SET ai_draft_status = 'ASKING', intake = NULL
WHERE ai_draft_status = 'QUESTIONS'
  AND (SELECT count(*) FROM jsonb_array_elements(intake -> 'questions') q
       WHERE q ->> 'answer' IS NULL) > 1;
