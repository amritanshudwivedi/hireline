package com.hireline.core.candidate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.hireline.core.interview.CandidateInput;

/**
 * Feedback in a rejection email. The AI drafts a few points from what the candidate may be told (which
 * requirements their resume showed, how the AI interview went), code checks them here, and the recruiter edits
 * them in the Reject form. What is sent is the recruiter's text, inside our template (design rule 11).
 */
public final class RejectionFeedback {

    public static final int MAX_POINTS = 3;
    public static final int MAX_POINT = 240;
    /** The recruiter's edited text, as sent. */
    public static final int MAX_TEXT = 1200;

    /** Numbers and ranking: the candidate gets advice, never their score or rank. */
    static final Pattern RESULT_TALK = Pattern.compile(
            "\\b(scored?|scores|scoring|ranked|ranking|rated|rating|out of \\d+|percent(age)?"
                    + "|recommendation|borderline|must-have|nice-to-have|critical-to-hire|weight(ed|ing)?)\\b"
                    + "|\\d+\\s*(%|/\\s*\\d+)",
            Pattern.CASE_INSENSITIVE);

    /** Who the candidate is, never what they showed: no protected characteristic or anything close to one. */
    static final Pattern PERSONAL_TALK = Pattern.compile(
            "\\b(age|aged|young(er)?|old(er)?|gender|male|female|man|woman|religio\\w*|caste|married|marital|pregnan\\w*"
                    + "|disab\\w*|health|accent|nationality|ethnic\\w*|race|native speaker|family|children)\\b",
            Pattern.CASE_INSENSITIVE);

    private RejectionFeedback() {
    }

    public static List<String> problems(List<String> points) {
        return problems(points, List.of());
    }

    /**
     * What is wrong with the AI's points; empty when they may be shown to the recruiter. The checks read only the
     * AI's own words: the names it was given (the role, a requirement such as "100% quota attainment" or "selling to
     * health clinics", a skill) are left out first, so a domain word in them never fails a draft.
     */
    public static List<String> problems(List<String> points, List<String> given) {
        List<String> problems = new ArrayList<>();
        if (points.isEmpty() || points.size() > MAX_POINTS) {
            problems.add("give 1 to " + MAX_POINTS + " points");
        }
        for (String point : points) {
            if (point.isBlank() || point.length() > MAX_POINT) {
                problems.add("each point is one sentence of at most " + MAX_POINT + " characters");
            }
            String own = withoutGiven(point, given);
            found(RESULT_TALK, own).ifPresent(f -> problems.add("no scores, ranks or internal labels (\"" + f + "\")"));
            found(PERSONAL_TALK, own).ifPresent(f -> problems.add("nothing about who the candidate is (\"" + f + "\")"));
            CandidateInput.manipulationPhrase(point).ifPresent(f -> problems.add("reads like an instruction (\"" + f + "\")"));
        }
        return problems;
    }

    /** The points as the Reject form shows them, one "- " line each. */
    public static String text(List<String> points) {
        return String.join("\n", points.stream().map(p -> "- " + p.strip()).toList());
    }

    /** The recruiter's text for the email: "" when left empty, else a short lead-in and the text. */
    public static String forEmail(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return "\nA few notes from us that may help you:\n\n" + text.strip().replace("\r\n", "\n") + "\n";
    }

    /** The point with each given name taken out (longest first, case ignored). */
    static String withoutGiven(String point, List<String> given) {
        String own = point;
        for (String name : given.stream().filter(n -> n != null && !n.isBlank())
                .sorted((a, b) -> b.length() - a.length()).toList()) {
            own = Pattern.compile(Pattern.quote(name.strip()), Pattern.CASE_INSENSITIVE).matcher(own).replaceAll(" ");
        }
        return own;
    }

    private static Optional<String> found(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? Optional.of(m.group()) : Optional.empty();
    }
}
