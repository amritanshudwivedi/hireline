package com.hireline.app.candidate;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.candidate.RejectionFeedback;

/** The AI's feedback points, checked by RejectionFeedback: refused (retry once, then FAILED) if any check fails. */
class RejectionFeedbackReader implements OutputReader<List<String>> {

    private final List<String> given;

    /** @param given the role, requirement and skill names the AI was given: it may repeat them */
    RejectionFeedbackReader(List<String> given) {
        this.given = given;
    }

    @Override
    public List<String> read(JsonNode output) {
        JsonNode list = LenientJson.of(output).get("points", "feedback");
        if (list == null || !list.isArray()) {
            throw new InvalidLlmOutputException("missing 'points' (a list)");
        }
        List<String> points = new ArrayList<>();
        for (JsonNode item : list) {
            String point = item.isTextual() ? item.asText() : LenientJson.of(item).text("point", "text");
            points.add(point == null ? "" : point.strip());
        }
        List<String> problems = RejectionFeedback.problems(points, given);
        if (!problems.isEmpty()) {
            throw new InvalidLlmOutputException(String.join("; ", problems));
        }
        return points;
    }
}
