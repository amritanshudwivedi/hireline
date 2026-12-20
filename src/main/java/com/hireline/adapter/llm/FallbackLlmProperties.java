package com.hireline.adapter.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The second AI provider, tried when the main one fails (hireline.llm.fallback). provider "none" (default) turns it
 * off; "openai-compatible" builds it, e.g. for OpenAI. Timeouts are the main provider's.
 *
 * @param tokenLimitField the request field for the answer's length: OpenAI takes max_completion_tokens (max_tokens is
 *                        refused by its newer models)
 * @param temperature     0 for repeatable answers; empty for models that accept only their default (OpenAI's
 *                        reasoning models)
 */
@ConfigurationProperties("hireline.llm.fallback")
public record FallbackLlmProperties(
        String provider,
        String baseUrl,
        String apiKey,
        String model,
        int maxTokens,
        String tokenLimitField,
        Double temperature,
        String extraBodyJson) {

    /** Never print the key. */
    @Override
    public String toString() {
        return "FallbackLlmProperties[provider=" + provider + ", baseUrl=" + baseUrl + ", model=" + model
                + ", apiKey=" + (apiKey == null || apiKey.isBlank() ? "<missing>" : "<set>") + "]";
    }
}
