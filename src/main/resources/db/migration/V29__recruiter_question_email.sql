-- Step 11 follow-up: a candidate's question the AI passed on is emailed to the recruiter (RECRUITER_QUESTION), and
-- the recruiter's reply typed in the app is emailed to the candidate (RECRUITER_REPLY).
ALTER TABLE email_message DROP CONSTRAINT email_message_kind_check;
ALTER TABLE email_message ADD CONSTRAINT email_message_kind_check
    CHECK (kind IN ('THANK_YOU', 'INTERVIEW_INVITE', 'NEXT_ROUND', 'REJECTION', 'BOOKING_CONFIRMED', 'BOOKING_REMINDER',
                    'INTERVIEWER_BOOKING', 'RECRUITER_QUESTION', 'RECRUITER_REPLY'));
