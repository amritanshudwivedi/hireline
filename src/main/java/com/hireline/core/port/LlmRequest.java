package com.hireline.core.port;

import java.util.Objects;

/**
 * One call to the LLM.
 *
 * @param promptName    which prompt file this came from, e.g. "draft-role-profile"
 * @param promptVersion version of that prompt file, recorded on every saved result
 * @param systemPrompt  instructions, loaded from the prompt file
 * @param userContent   the input being processed (goal text, resume text, ...)
 */
public record LlmRequest(String promptName, String promptVersion, String systemPrompt, String userContent) {

    public LlmRequest {
        Objects.requireNonNull(promptName, "promptName");
        Objects.requireNonNull(promptVersion, "promptVersion");
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(userContent, "userContent");
    }
}
