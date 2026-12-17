-- Design rule 8: cache validated LLM answers so the same input never pays twice.
-- cache_key = SHA-256 of (prompt name, prompt version, model, prompt text, input); see StructuredLlmCall.
CREATE TABLE llm_cache (
    cache_key      text         PRIMARY KEY,
    prompt_name    text         NOT NULL,
    prompt_version text         NOT NULL,
    model          text         NOT NULL,
    response_text  text         NOT NULL,
    created_at     timestamptz  NOT NULL DEFAULT now()
);
