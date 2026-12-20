package com.hireline.core.port;

/**
 * A second AI provider (hireline.llm.fallback), for when the main one fails: an error, a timeout, or an answer our
 * checks refuse after the retry (design rule 6). Only a bean when configured.
 */
public record FallbackLlm(LlmClient client) {
}
