package com.hireline.core.manager;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One tool call the assistant asked for. The tools are fixed and owned by code; a candidate is named only by a
 * handle (C1, C2, …) a read tool gave in this turn, never by the AI.
 */
public record ManagerCall(String tool, String candidate, String decision, String reason, String stage, Integer limit,
                          String text) {

    public static final String LIST = "list_candidates";
    public static final String EXPLAIN = "explain_candidate";
    public static final String PROPOSE = "propose_decision";
    public static final String REPLY = "reply";
    public static final Set<String> TOOLS = Set.of(LIST, EXPLAIN, PROPOSE, REPLY);

    /** Code limits on one answer: the AI cannot talk its way past them. */
    public static final int MAX_STEPS = 5;
    public static final int MAX_CALLS_PER_STEP = 8;
    public static final int MAX_PROPOSALS = 3;
    public static final int MAX_LIST = 10;
    public static final int MAX_REPLY = 800;

    public record Step(List<ManagerCall> calls) {
    }

    /**
     * A reason the assistant gives for a proposal must be the manager's own words: found in their message (case,
     * spacing and punctuation ignored). The AI never writes the manager's reason; with none, the manager types it.
     */
    public static boolean ownWords(String reason, String message) {
        String r = plain(reason);
        return r.length() >= 3 && plain(message).contains(r);
    }

    private static String plain(String text) {
        String s = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return s.replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
