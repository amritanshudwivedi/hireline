-- The stage a stage email was for (INTERVIEW_INVITE → ROUND_1, NEXT_ROUND → the round entered,
-- REJECTION → REJECTED). "Send again" works only while the candidate is still in that stage.
-- NULL for emails not tied to a stage (THANK_YOU).
ALTER TABLE email_message ADD COLUMN for_stage text;

UPDATE email_message SET for_stage = 'ROUND_1' WHERE kind = 'INTERVIEW_INVITE';
UPDATE email_message SET for_stage = 'REJECTED' WHERE kind = 'REJECTION';

-- A "next round" email is queued in the same transaction as the move into that round, so the candidate's
-- latest move into a round at or before the email's creation is the round it was for.
UPDATE email_message e
SET for_stage = (SELECT s.to_stage FROM stage_event s
                 WHERE s.candidate_id = e.candidate_id AND s.to_stage LIKE 'ROUND\_%' AND s.created_at <= e.created_at
                 ORDER BY s.created_at DESC, s.id DESC LIMIT 1)
WHERE e.kind = 'NEXT_ROUND';
