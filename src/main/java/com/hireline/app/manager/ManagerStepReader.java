package com.hireline.app.manager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.manager.ManagerCall;

/**
 * Reads one step of the assistant: {@code {"calls": [{"tool": "...", "candidate": "C1", ...}]}}. Small slips are
 * normalized; an unknown tool, too many calls, or a call missing what it needs is invalid (retry once, rule 6).
 */
class ManagerStepReader implements StructuredLlmCall.OutputReader<ManagerCall.Step> {

    @Override
    public ManagerCall.Step read(JsonNode output) {
        JsonNode calls = LenientJson.of(output).get("calls", "tool_calls", "actions");
        if (calls == null || !calls.isArray() || calls.isEmpty()) {
            throw new InvalidLlmOutputException("'calls' should be a non-empty list");
        }
        if (calls.size() > ManagerCall.MAX_CALLS_PER_STEP) {
            throw new InvalidLlmOutputException("at most " + ManagerCall.MAX_CALLS_PER_STEP + " calls per step");
        }
        List<ManagerCall> read = new ArrayList<>();
        for (JsonNode node : calls) {
            LenientJson call = LenientJson.of(node);
            String tool = call.text("tool", "name");
            tool = tool == null ? null : tool.toLowerCase(Locale.ROOT).replace('-', '_');
            if (tool == null || !ManagerCall.TOOLS.contains(tool)) {
                throw new InvalidLlmOutputException("unknown tool: " + tool);
            }
            String candidate = call.text("candidate", "candidate_id", "id");
            String decision = call.text("decision", "action");
            String text = ManagerCall.LIST.equals(tool) ? call.text("name", "text") : call.text("text", "message", "answer");
            JsonNode limit = call.get("limit");
            if ((ManagerCall.EXPLAIN.equals(tool) || ManagerCall.PROPOSE.equals(tool)) && candidate == null) {
                throw new InvalidLlmOutputException(tool + " needs a candidate (a handle such as C1)");
            }
            if (ManagerCall.PROPOSE.equals(tool) && decision == null) {
                throw new InvalidLlmOutputException("propose_decision needs a decision: shortlist or pass");
            }
            if (ManagerCall.REPLY.equals(tool) && (text == null || text.isBlank())) {
                throw new InvalidLlmOutputException("reply needs a text");
            }
            read.add(new ManagerCall(tool, candidate == null ? null : candidate.strip().toUpperCase(Locale.ROOT),
                    decision == null ? null : decision.strip().toLowerCase(Locale.ROOT), call.text("reason", "why"),
                    call.text("stage"), limit != null && limit.canConvertToInt() ? limit.asInt() : null, text));
        }
        return new ManagerCall.Step(read);
    }
}
