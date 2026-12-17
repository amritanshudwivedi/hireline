package com.hireline.app.candidate;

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
import com.hireline.core.resume.Match;

/**
 * Reads the AI's answer (shape: prompts/extract-resume-facts.v1.md).
 * Criteria are sent with ids C1..Cn, so answers are matched by id, not by retyped names.
 * Every criterion must be answered, or the output is invalid and retried.
 */
class ResumeReadingReader implements OutputReader<ResumeReading> {

    private static final Pattern CRITERION_ID = Pattern.compile("^c?\\s*(\\d+)$");
    private static final int MAX_NAME_LENGTH = 100;

    private final List<String> criteria;

    /** @param criteria criterion names; position i is sent to the AI as C(i+1) */
    ResumeReadingReader(List<String> criteria) {
        this.criteria = List.copyOf(criteria);
    }

    static String criterionId(int index) {
        return "C" + (index + 1);
    }

    @Override
    public ResumeReading read(JsonNode output) {
        LenientJson root = LenientJson.of(output);
        JsonNode list = root.get("facts", "results");
        if (list == null || !list.isArray()) {
            throw new InvalidLlmOutputException("missing 'facts' list");
        }

        Map<Integer, ResumeReading.Claim> byIndex = new TreeMap<>();
        for (JsonNode item : list) {
            LenientJson fact = LenientJson.of(item);
            Integer index = index(fact.text("criterion_id", "id"));
            if (index == null || byIndex.containsKey(index)) {
                continue; // unknown id or a duplicate: the first answer per criterion wins
            }
            byIndex.put(index, new ResumeReading.Claim(
                    criteria.get(index),
                    match(fact),
                    orEmpty(fact.text("value", "summary")),
                    orEmpty(fact.text("quote", "evidence_quote", "evidence"))));
        }

        List<String> missing = new ArrayList<>();
        for (int i = 0; i < criteria.size(); i++) {
            if (!byIndex.containsKey(i)) {
                missing.add(criterionId(i));
            }
        }
        if (!missing.isEmpty()) {
            throw new InvalidLlmOutputException("no answer for " + String.join(", ", missing));
        }
        return new ResumeReading(name(root.text("candidate_name", "name")), new ArrayList<>(byIndex.values()));
    }

    /** "C3", "c3" or "3" → index 2; anything else → null. */
    private Integer index(String id) {
        if (id == null) {
            return null;
        }
        Matcher m = CRITERION_ID.matcher(id.strip().toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            return null;
        }
        int index = Integer.parseInt(m.group(1)) - 1;
        return index >= 0 && index < criteria.size() ? index : null;
    }

    private static Match match(LenientJson fact) {
        JsonNode flag = fact.get("match", "met");
        if (flag != null && flag.isBoolean()) {
            return flag.asBoolean() ? Match.YES : Match.NO;
        }
        String word = flag == null ? "" : LenientJson.normalizeKey(flag.asText());
        return switch (word) {
            case "yes", "met", "true" -> Match.YES;
            case "partial", "partly", "partiallymet", "some" -> Match.PARTIAL;
            case "no", "notmet", "false", "none", "unknown" -> Match.NO;
            default -> throw new InvalidLlmOutputException("match should be YES, PARTIAL or NO, got: " + flag);
        };
    }

    private static String name(String name) {
        if (name == null || name.isBlank() || name.equalsIgnoreCase("null")) {
            return null;
        }
        return name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }
}
