-- A move out of round 1 now closes the candidate's unused or unfinished AI interview (MoveStage).
-- Close the ones left open by moves made before that, so a rejected or advanced candidate's old link stops working.
UPDATE interview i
SET status = 'EXPIRED', awaiting_buyer = false
FROM candidate c
WHERE c.id = i.candidate_id
  AND i.status IN ('PENDING', 'IN_PROGRESS')
  AND c.stage <> 'ROUND_1';
