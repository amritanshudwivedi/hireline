-- Phase 3a: resumes are read by the AI in the background, criterion by criterion.

-- The AI's background job on a candidate's resume (not the hiring stage, which is candidate.stage).
ALTER TABLE candidate
    ADD COLUMN ai_facts_status text NOT NULL DEFAULT 'EXTRACTING'
        CHECK (ai_facts_status IN ('EXTRACTING', 'DONE', 'FAILED')),
    ADD COLUMN ai_facts_error text;

-- match: how well the resume shows the criterion, as the AI reads it.
-- quote_verified: code found evidence_quote in the resume text. An unverified quote is never trusted.
ALTER TABLE resume_fact
    ADD COLUMN match text NOT NULL CHECK (match IN ('YES', 'PARTIAL', 'NO')),
    ADD COLUMN quote_verified boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT resume_fact_one_per_criterion UNIQUE (candidate_id, criterion);
