-- A move out of round 1 now closes the candidate's unused or unfinished AI interview (MoveStage), and marks it, so an
-- undo reopens only an interview a move closed, never one that ended on its own.
ALTER TABLE interview ADD COLUMN closed_by_move boolean NOT NULL DEFAULT false;

-- Close the ones left open by moves made before that, so a rejected or advanced candidate's old link stops working.
UPDATE interview i
SET status = 'EXPIRED', awaiting_buyer = false, closed_by_move = true
FROM candidate c
WHERE c.id = i.candidate_id
  AND i.status IN ('PENDING', 'IN_PROGRESS')
  AND c.stage <> 'ROUND_1';
