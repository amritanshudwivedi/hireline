package com.hireline.app.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.agent.AgentCall;

/**
 * Reads one agent step: {@code {"calls": [{"tool": "...", "option": "R1", "why": "...", "summary": "..."}]}}.
 * Small slips are normalized (key spelling, tool name case); an unknown tool, too many calls, or a propose
 * without an option or a why is invalid, so the call is retried once (design rule 6).
 */
class AgentStepReader implements StructuredLlmCall.OutputReader<AgentCall.Step> {

    @Override
    public AgentCall.Step read(JsonNode output) {
        JsonNode calls = LenientJson.of(output).get("calls", "tool_calls", "actions");
        if (calls == null || !calls.isArray() || calls.isEmpty()) {
            throw new InvalidLlmOutputException("'calls' should be a non-empty list");
        }
        if (calls.size() > AgentCall.MAX_CALLS_PER_STEP) {
            throw new InvalidLlmOutputException("at most " + AgentCall.MAX_CALLS_PER_STEP + " calls per step, got " + calls.size());
        }
        List<AgentCall> read = new ArrayList<>();
        for (JsonNode node : calls) {
            LenientJson call = LenientJson.of(node);
            String tool = call.text("tool", "name");
            tool = tool == null ? null : tool.toLowerCase(Locale.ROOT).replace('-', '_');
            if (tool == null || !AgentCall.TOOLS.contains(tool)) {
                throw new InvalidLlmOutputException("unknown tool: " + tool);
            }
            String option = call.text("option", "option_id");
            String why = call.text("why", "reason");
            String summary = call.text("summary");
            if (AgentCall.PROPOSE.equals(tool) && (option == null || why == null)) {
                throw new InvalidLlmOutputException("propose needs an option and a why");
            }
            read.add(new AgentCall(tool, option == null ? null : option.toUpperCase(Locale.ROOT), why, summary));
        }
        return new AgentCall.Step(read);
    }
}
