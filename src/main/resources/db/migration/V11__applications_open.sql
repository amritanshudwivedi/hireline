-- Whether a job accepts applications, kept apart from the hiring deadline (hires done by),
-- so a recruiter can close early or reopen without changing the goal.
ALTER TABLE hiring_goal
    ADD COLUMN applications_open       boolean NOT NULL DEFAULT true,
    ADD COLUMN applications_close_on   date,          -- last day to apply; NULL = no end date
    ADD COLUMN applications_changed_by text,
    ADD COLUMN applications_changed_at timestamptz;
