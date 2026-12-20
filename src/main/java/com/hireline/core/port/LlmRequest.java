package com.hireline.core.port;

import java.util.Objects;

/**
 * One call to the LLM.
 *
 * @param promptName    which prompt file this came from, e.g. "draft-role-profile"
 * @param promptVersion version of that prompt file, recorded on every saved result
 * @param systemPrompt  instructions, loaded from the prompt file
 * @param userContent   the input being processed (goal text, resume text, ...)
 * @param candidateId   who the call is about, for cost per candidate only; null for goal-level calls
 */
public record LlmRequest(String promptName, String promptVersion, String systemPrompt, String userContent,
                         Long candidateId, Long goalId) {

    public LlmRequest {
        Objects.requireNonNull(promptName, "promptName");
        Objects.requireNonNull(promptVersion, "promptVersion");
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(userContent, "userContent");
    }

    public LlmRequest(String promptName, String promptVersion, String systemPrompt, String userContent) {
        this(promptName, promptVersion, systemPrompt, userContent, null, null);
    }

    /**
     * The candidate this call is about, for the AI usage page (cost per candidate). Not part of the cache key and
     * never sent to the AI.
     */
    public LlmRequest about(long candidateId) {
        return new LlmRequest(promptName, promptVersion, systemPrompt, userContent, candidateId, goalId);
    }

    /**
     * The goal a goal-level call is for (intake, profile drafts, the agent), for cost per goal. A call about a
     * candidate needs none: the candidate's goal is used. Not part of the cache key and never sent to the AI.
     */
    public LlmRequest forGoal(long goalId) {
        return new LlmRequest(promptName, promptVersion, systemPrompt, userContent, candidateId, goalId);
    }
}
