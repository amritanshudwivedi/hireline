-- Token and cost monitoring: one row per AI call (or cache hit), with what it was for and who it was about.
CREATE TABLE llm_usage (
    id            bigserial   PRIMARY KEY,
    created_at    timestamptz NOT NULL DEFAULT now(),
    prompt_name   text        NOT NULL,
    feature       text        NOT NULL,
    model         text        NOT NULL,
    outcome       text        NOT NULL CHECK (outcome IN ('PAID', 'INVALID', 'CACHE_HIT')),
    -- Kept when the candidate deletes their data: the money was spent; only the link to them goes.
    candidate_id  bigint      REFERENCES candidate (id) ON DELETE SET NULL,
    input_tokens  bigint      NOT NULL DEFAULT 0,
    output_tokens bigint      NOT NULL DEFAULT 0,
    -- Dollars, at the configured price when the call was made; NULL when the model had no price.
    cost_usd      numeric(14, 6)
);
CREATE INDEX llm_usage_candidate ON llm_usage (candidate_id);

-- A cache hit counts what it saved: the tokens of the call that paid for the cached answer (0 for older rows).
ALTER TABLE llm_cache ADD COLUMN input_tokens  bigint NOT NULL DEFAULT 0;
ALTER TABLE llm_cache ADD COLUMN output_tokens bigint NOT NULL DEFAULT 0;
