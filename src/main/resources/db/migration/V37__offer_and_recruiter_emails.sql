-- The offer email to the candidate, and two emails to the recruiter: an interviewer's verdict, an AI interview scored.
ALTER TABLE email_message DROP CONSTRAINT email_message_kind_check;
ALTER TABLE email_message ADD CONSTRAINT email_message_kind_check
    CHECK (kind IN ('THANK_YOU', 'INTERVIEW_INVITE', 'NEXT_ROUND', 'REJECTION', 'BOOKING_CONFIRMED', 'BOOKING_REMINDER',
                    'INTERVIEWER_BOOKING', 'RECRUITER_QUESTION', 'RECRUITER_REPLY', 'MANAGER_DECISION', 'OFFER',
                    'INTERVIEWER_VERDICT', 'INTERVIEW_SCORED'));
