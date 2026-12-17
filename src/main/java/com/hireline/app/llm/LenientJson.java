package com.hireline.app.llm;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Forgiving reader for one LLM JSON object (design rule 6: normalize small slips, then validate).
 * <ul>
 *   <li>Field names ignore case, '_', '-' and spaces: target_hires = targetHires = Target-Hires.</li>
 *   <li>A field can be looked up under several names (aliases).</li>
 *   <li>Integers may arrive as text: "8", "8.0", "8/10", "20 people" all read as the leading number.</li>
 * </ul>
 * Anything it cannot make sense of is an {@link InvalidLlmOutputException}, never a guess.
 */
public final class LenientJson {

    private static final Pattern LEADING_NUMBER = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)?)");

    private final Map<String, JsonNode> fields = new HashMap<>();

    private LenientJson(JsonNode object) {
        object.properties().forEach(e -> fields.putIfAbsent(normalizeKey(e.getKey()), e.getValue()));
    }

    public static LenientJson of(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new InvalidLlmOutputException("expected a JSON object");
        }
        return new LenientJson(node);
    }

    /** First non-null value found under any of the names, or null. */
    public JsonNode get(String... names) {
        for (String name : names) {
            JsonNode value = fields.get(normalizeKey(name));
            if (value != null && !value.isNull()) {
                return value;
            }
        }
        return null;
    }

    public String text(String... names) {
        JsonNode value = get(names);
        if (value == null) {
            return null;
        }
        if (!value.isValueNode()) {
            throw new InvalidLlmOutputException("'" + names[0] + "' should be text");
        }
        String text = value.asText().strip();
        return text.isEmpty() ? null : text;
    }

    public Integer integer(String... names) {
        JsonNode value = get(names);
        if (value == null) {
            return null;
        }
        if (value.isNumber()) {
            return (int) Math.round(value.asDouble());
        }
        Matcher m = LEADING_NUMBER.matcher(value.asText());
        if (value.isTextual() && m.find()) {
            return (int) Math.round(Double.parseDouble(m.group(1)));
        }
        throw new InvalidLlmOutputException("'" + names[0] + "' should be a number, got: " + value);
    }

    public static String normalizeKey(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[_\\-\\s]", "");
    }
}
