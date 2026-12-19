-- Interviewers become a real actor: an email, a department and a team, and a private link (no login) to their
-- own page, where they send feedback on the rounds they run.
ALTER TABLE interviewer
    ADD COLUMN email        text,
    ADD COLUMN department   text,
    ADD COLUMN team         text,
    -- 122 random bits from Postgres's strong generator; a volatile default gives every existing row its own.
    ADD COLUMN access_token text NOT NULL DEFAULT replace(gen_random_uuid()::text, '-', '');
CREATE UNIQUE INDEX interviewer_access_token ON interviewer (access_token);

UPDATE interviewer SET email = 'kavya.menon@example.com',     department = 'Sales',       team = 'SMB sales'        WHERE name = 'Kavya Menon';
UPDATE interviewer SET email = 'arjun.bhatia@example.com',    department = 'Sales',       team = 'Enterprise sales' WHERE name = 'Arjun Bhatia';
UPDATE interviewer SET email = 'leela.iyer@example.com',      department = 'Revenue ops', team = 'Sales operations' WHERE name = 'Leela Iyer';
UPDATE interviewer SET email = 'rohan.kapoor@example.com',    department = 'Sales',       team = 'Sales leadership' WHERE name = 'Rohan Kapoor';
UPDATE interviewer SET email = 'sana.qureshi@example.com',    department = 'People',      team = 'HR'               WHERE name = 'Sana Qureshi';
UPDATE interviewer SET email = 'vikram.desai@example.com',    department = 'Sales',       team = 'Inside sales'     WHERE name = 'Vikram Desai';
UPDATE interviewer SET email = 'ishaan.malhotra@example.com', department = 'Sales',       team = 'SDR team'         WHERE name = 'Ishaan Malhotra';

-- Feedback from the interviewer's own page: their verdict (required there), notes, and an optional transcript
-- that the AI summarizes with quotes (the AI never sets the verdict). The recruiter's typed feedback stays.
ALTER TABLE round_feedback
    ALTER COLUMN feedback DROP NOT NULL,
    ADD COLUMN source         text NOT NULL DEFAULT 'RECRUITER' CHECK (source IN ('RECRUITER', 'INTERVIEWER')),
    ADD COLUMN verdict        text CHECK (verdict IN ('STRONG_HIRE', 'WEAK_HIRE', 'NO_HIRE')),
    ADD COLUMN transcript     text,
    ADD COLUMN summary_status text CHECK (summary_status IN ('SUMMARIZING', 'DONE', 'FAILED')),
    ADD COLUMN summary        jsonb,
    ADD COLUMN summary_error  text,
    ADD COLUMN prompt_version text,
    ADD COLUMN model          text;

-- The interviewer hears when a candidate books (or moves) a time with them.
ALTER TABLE email_message DROP CONSTRAINT email_message_kind_check;
ALTER TABLE email_message ADD CONSTRAINT email_message_kind_check
    CHECK (kind IN ('THANK_YOU', 'INTERVIEW_INVITE', 'NEXT_ROUND', 'REJECTION', 'BOOKING_CONFIRMED', 'BOOKING_REMINDER',
                    'INTERVIEWER_BOOKING'));
