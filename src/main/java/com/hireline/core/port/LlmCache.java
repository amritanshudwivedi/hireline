package com.hireline.core.port;

import java.util.Optional;

/**
 * Saved LLM answers, so the same input never pays for the same call twice (design rule 8).
 * Only answers that passed validation are saved.
 */
public interface LlmCache {

    Optional<LlmResponse> find(String key);

    /** Inserts, or replaces an entry that no longer passes validation. */
    void save(String key, String promptName, LlmResponse response);
}
