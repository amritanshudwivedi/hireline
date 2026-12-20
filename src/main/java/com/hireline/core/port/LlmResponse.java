package com.hireline.core.port;

/**
 * Raw LLM output plus what is needed to trace it back (design rule 7).
 *
 * @param rawJson       the model's JSON text, not yet validated
 * @param model         model that produced it, e.g. "fake" or a provider model id
 * @param promptVersion prompt version that produced it, copied from the request
 * @param inputTokens   tokens the provider counted for the prompt; 0 when unknown
 * @param outputTokens  tokens it counted for the answer; 0 when unknown
 */
public record LlmResponse(String rawJson, String model, String promptVersion, long inputTokens, long outputTokens) {

    /** Without token counts (an answer cached before they were kept). */
    public LlmResponse(String rawJson, String model, String promptVersion) {
        this(rawJson, model, promptVersion, 0, 0);
    }
}
