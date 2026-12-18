package com.hireline.app.interview;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.LenientJson;
import com.hireline.app.llm.StructuredLlmCall.OutputReader;
import com.hireline.core.interview.Decision;
import com.hireline.core.interview.RoundOneSummary;

/**
 * Reads the scoring answer (prompts/score-interview.v1.md). Skills are sent as S1..Sn and matched by id;
 * every skill needs a whole-number score from 1 to 5 ("4/5" is read as 4), or the answer is retried.
 */
class InterviewScoreReader implements OutputReader<ScoredInterview> {

    private static final Pattern SKILL_ID = Pattern.compile("^s?\\s*(\\d+)$");
    private static final int MAX_POINTS = 3;

    private final int skillCount;

    InterviewScoreReader(int skillCount) {
        this.skillCount = skillCount;
    }

    static String skillId(int index) {
        return "S" + (index + 1);
    }

    @Override
    public ScoredInterview read(JsonNode output) {
        LenientJson root = LenientJson.of(output);
        JsonNode list = root.get("scores", "ratings");
        if (list == null || !list.isArray()) {
            throw new InvalidLlmOutputException("missing 'scores' list");
        }
        Map<Integer, ScoredInterview.Rating> byIndex = new TreeMap<>();
        for (JsonNode item : list) {
            LenientJson rating = LenientJson.of(item);
            Integer index = index(rating.text("skill_id", "id"));
            if (index == null || byIndex.containsKey(index)) {
                continue;
            }
            Integer score = rating.integer("score", "rating");
            if (score == null || score < 1 || score > 5) {
                throw new InvalidLlmOutputException("score for " + skillId(index) + " must be 1 to 5, got: " + score);
            }
            byIndex.put(index, new ScoredInterview.Rating(index, score,
                    orEmpty(rating.text("quote", "evidence")), orEmpty(rating.text("reason", "why"))));
        }
        for (int i = 0; i < skillCount; i++) {
            if (!byIndex.containsKey(i)) {
                throw new InvalidLlmOutputException("no score for " + skillId(i));
            }
        }

        // Optional: no block means nothing was noticed. The code's own phrase check runs either way.
        JsonNode flagNode = root.get("manipulation_attempt", "manipulation");
        LenientJson manipulation = flagNode != null && flagNode.isObject() ? LenientJson.of(flagNode) : null;
        JsonNode detected = manipulation == null ? null : manipulation.get("detected");
        LenientJson summary = LenientJson.of(root.get("summary"));
        return new ScoredInterview(new ArrayList<>(byIndex.values()),
                detected != null && detected.asBoolean(false),
                manipulation == null ? "" : orEmpty(manipulation.text("quote")),
                new RoundOneSummary(points(summary.get("strengths")), points(summary.get("concerns")),
                        recommendation(summary.text("recommendation")),
                        orEmpty(summary.text("recommendation_reason", "reason"))));
    }

    private Integer index(String id) {
        if (id == null) {
            return null;
        }
        Matcher m = SKILL_ID.matcher(id.strip().toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            return null;
        }
        int index = Integer.parseInt(m.group(1)) - 1;
        return index >= 0 && index < skillCount ? index : null;
    }

    private static List<String> points(JsonNode node) {
        List<String> points = new ArrayList<>();
        if (node != null && node.isArray()) {
            node.forEach(point -> {
                if (points.size() < MAX_POINTS && !point.asText().isBlank()) {
                    points.add(point.asText().strip());
                }
            });
        }
        return points;
    }

    private static Decision recommendation(String word) {
        String w = word == null ? "" : LenientJson.normalizeKey(word);
        return switch (w) {
            case "advance", "proceed", "yes", "hire" -> Decision.ADVANCE;
            case "borderline", "maybe", "unsure", "hold" -> Decision.BORDERLINE;
            case "reject", "no", "decline" -> Decision.REJECT;
            default -> throw new InvalidLlmOutputException("recommendation should be ADVANCE, BORDERLINE or REJECT, got: " + word);
        };
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }
}
