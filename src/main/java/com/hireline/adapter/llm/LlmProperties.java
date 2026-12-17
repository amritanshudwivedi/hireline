package com.hireline.adapter.llm;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * hireline.llm.* settings. Values come from environment variables (see .env.example).
 *
 * @param provider      "fake" (default, offline) or "openai-compatible"
 * @param extraBodyJson provider-specific request fields as a JSON object, merged into every request
 */
@ConfigurationProperties("hireline.llm")
public record LlmProperties(
        String provider,
        String baseUrl,
        String apiKey,
        String model,
        int maxTokens,
        Duration connectTimeout,
        Duration readTimeout,
        String extraBodyJson) {

    /** Never print the key, e.g. in startup failure reports. */
    @Override
    public String toString() {
        return "LlmProperties[provider=" + provider + ", baseUrl=" + baseUrl + ", model=" + model
                + ", apiKey=" + (apiKey == null || apiKey.isBlank() ? "<missing>" : "<set>") + "]";
    }
}
