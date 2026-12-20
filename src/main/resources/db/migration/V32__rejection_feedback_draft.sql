-- Feedback for a candidate the recruiter is about to reject: the AI's draft, shown in the Reject form for the
-- recruiter to edit. One per candidate (a new draft replaces it). What the candidate gets is the recruiter's edited
-- text, kept in the rejection email's body (email_message); this row is only the draft.
CREATE TABLE rejection_feedback_draft (
    candidate_id   bigint PRIMARY KEY REFERENCES candidate (id) ON DELETE CASCADE,
    status         text NOT NULL CHECK (status IN ('DRAFTING', 'DONE', 'FAILED')),
    -- Each "Draft with AI" press gets a new run; only that call may save, so a late answer from an earlier one
    -- (before a stage move or a restart) never lands on the draft the recruiter asked for.
    run            uuid NOT NULL DEFAULT gen_random_uuid(),
    draft          text,
    -- What the draft was written from (a hash of the AI's input, without the previous draft): a draft whose facts
    -- changed since (the AI interview was scored, a new profile approved) is not shown.
    input_hash     text,
    error          text,
    prompt_version text,
    model          text,
    created_at     timestamptz NOT NULL DEFAULT now()
);
