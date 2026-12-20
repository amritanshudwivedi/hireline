package com.hireline.core.port;

import com.hireline.core.usage.LlmUsage;

/** Where every AI call's tokens and cost are written (llm_usage). */
public interface LlmUsageLog {

    void record(LlmUsage usage);

    /** How usage is grouped for the AI usage page. */
    enum Group { ALL, FEATURE, MODEL, CANDIDATE, GOAL }

    /** Most cost first; for CANDIDATE only calls about a candidate, at most {@code limit} lines. */
    java.util.List<com.hireline.core.usage.UsageLine> summary(Group group, int limit);
}
