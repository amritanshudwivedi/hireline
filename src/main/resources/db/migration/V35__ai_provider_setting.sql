-- The in-app AI provider setting: which configured provider (LLM_* or LLM_FALLBACK_*) answers first, and which one,
-- if any, is asked when it fails. One row at most; no row = the order from the environment, as before.
CREATE TABLE ai_provider_setting (
    id                smallint    PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    main_provider     text        NOT NULL CHECK (main_provider IN ('LLM', 'LLM_FALLBACK')),
    fallback_provider text        CHECK (fallback_provider IN ('LLM', 'LLM_FALLBACK')),
    changed_at        timestamptz NOT NULL DEFAULT now(),
    CHECK (fallback_provider IS NULL OR fallback_provider <> main_provider)
);
