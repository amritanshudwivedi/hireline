-- Phase 5b: stages follow the candidate's round plan; recruiter moves record reason, recommendation and interviewer.

-- People who run human interview rounds. Shared by every goal. Made-up people, for the demo.
CREATE TABLE interviewer (
    id         bigserial    PRIMARY KEY,
    name       text         NOT NULL,
    role       text         NOT NULL,
    skills     text         NOT NULL,
    active     boolean      NOT NULL DEFAULT true,
    created_at timestamptz  NOT NULL DEFAULT now()
);

INSERT INTO interviewer (name, role, skills, active) VALUES
    ('Kavya Menon',   'Sales manager',            'SMB deals, discovery calls, mock deal reviews, coaching SDRs', true),
    ('Arjun Bhatia',  'Senior account executive', 'Enterprise deals, negotiation, multi-stakeholder selling', true),
    ('Leela Iyer',    'Sales operations lead',    'CRM hygiene, forecasting, pipeline reviews', true),
    ('Rohan Kapoor',  'Regional head of sales',   'Territory planning, final-round decisions, hiring bar', true),
    ('Sana Qureshi',  'HR business partner',      'Culture fit, working style, pay and joining expectations', true),
    ('Vikram Desai',  'Sales manager',            'Inside sales, cold outreach (left the team)', false);

-- The stage list: ROUND_1 to ROUND_7 replace the fixed AI_INTERVIEW, ROUND_2 and FINAL. All rows are APPLIED today.
ALTER TABLE candidate DROP CONSTRAINT candidate_stage_check;
ALTER TABLE candidate ADD CONSTRAINT candidate_stage_check CHECK (stage IN ('APPLIED', 'SCREENED',
    'ROUND_1', 'ROUND_2', 'ROUND_3', 'ROUND_4', 'ROUND_5', 'ROUND_6', 'ROUND_7', 'OFFER', 'HIRED', 'REJECTED'));
ALTER TABLE stage_event DROP CONSTRAINT stage_event_from_stage_check;
ALTER TABLE stage_event ADD CONSTRAINT stage_event_from_stage_check CHECK (from_stage IS NULL OR from_stage IN (
    'APPLIED', 'SCREENED', 'ROUND_1', 'ROUND_2', 'ROUND_3', 'ROUND_4', 'ROUND_5', 'ROUND_6', 'ROUND_7',
    'OFFER', 'HIRED', 'REJECTED'));
ALTER TABLE stage_event DROP CONSTRAINT stage_event_to_stage_check;
ALTER TABLE stage_event ADD CONSTRAINT stage_event_to_stage_check CHECK (to_stage IN (
    'APPLIED', 'SCREENED', 'ROUND_1', 'ROUND_2', 'ROUND_3', 'ROUND_4', 'ROUND_5', 'ROUND_6', 'ROUND_7',
    'OFFER', 'HIRED', 'REJECTED'));

-- The round plan a candidate follows, pinned when they enter round 1. DEFAULT: the version had no plan of its own.
ALTER TABLE candidate
    ADD COLUMN round_plan_version int,
    ADD COLUMN round_plan_source  text CHECK (round_plan_source IN ('PROFILE', 'DEFAULT'));

-- What each move was made against, and with whom. source: MANUAL (a person in the app), AGENT (Phase 7).
-- NULL on rows written before this.
ALTER TABLE stage_event
    ADD COLUMN recommendation           text CHECK (recommendation IN ('ADVANCE', 'BORDERLINE', 'REJECT')),
    ADD COLUMN overrides_recommendation boolean NOT NULL DEFAULT false,
    ADD COLUMN interviewer_id           bigint REFERENCES interviewer (id),
    ADD COLUMN source                   text CHECK (source IN ('MANUAL', 'AGENT'));
