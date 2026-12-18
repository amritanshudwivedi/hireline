-- Who ended the interview: the candidate (Finish), or a limit code enforces.
-- Only a limit can leave a skill "not reached"; older interviews stay NULL and are scored as before.
ALTER TABLE interview
    ADD COLUMN ended_by text CHECK (ended_by IN ('CANDIDATE', 'TURN_LIMIT', 'TIME_LIMIT'));
