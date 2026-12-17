package com.hireline.core.port;

/**
 * The single seam between HireLine and any LLM provider.
 *
 * <p>Deliberately a thin transport: it sends a prompt and returns the raw JSON text.
 * Parsing, normalizing and validating that JSON is the caller's job, because only the
 * caller knows the expected shape ("AI reads, code decides").
 */
public interface LlmClient {

    /** Model this client calls, known before calling: part of the cache key (design rule 8). */
    String model();

    /**
     * @throws LlmException if the provider fails or has no answer for this prompt
     */
    LlmResponse complete(LlmRequest request);
}
