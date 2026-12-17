package com.hireline.core.port;

/**
 * Raw LLM output plus what is needed to trace it back (design rule 7).
 *
 * @param rawJson       the model's JSON text, not yet validated
 * @param model         model that produced it, e.g. "fake" or a provider model id
 * @param promptVersion prompt version that produced it, copied from the request
 */
public record LlmResponse(String rawJson, String model, String promptVersion) {
}
