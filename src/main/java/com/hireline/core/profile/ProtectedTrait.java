package com.hireline.core.profile;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who a person is, never a reason to hire them: gender, age, religion, caste, marital status or family plans,
 * disability, sexual orientation, looks. A requirement like "Male candidate under 28" is unfair and against the
 * law in many places (the security review, 20 Dec 2026, saved one unchallenged), so code refuses it in the role
 * profile and in requests to the AI, whatever the AI or the recruiter writes.
 * <p>
 * Narrow on purpose, like {@link NotOnACv}: a trait is caught only as a requirement on the candidate ("women only",
 * "male candidates", "gender: male", "Hindu candidates preferred"), never as a market or product ("Selling to young
 * people", "pregnancy clinics", "the 18-25 age group", "disability insurance") or a statement of equal chances
 * ("regardless of gender, religion or caste"). An age is caught as an upper bound or a range in years in text that is
 * not about experience ("below 30 years", "max 28 yrs", "between 22 and 28 years"), or with an age word ("age limit").
 */
public final class ProtectedTrait {

    /** An age a hiring ad would name (18 to 59), not a count of years of experience or of anything else. */
    private static final String AGE = "(1[89]|[2-5]\\d)";
    private static final String NOT_EXPERIENCE = "(?!\\s*(\\+|of\\b|in\\b|exp|experience|selling|sales))";
    /** Who is wanted: the trait as a requirement on the candidate, never a market or a statement of equal chances. */
    private static final String WANTED = "(only|candidates?|applicants?|preferred|required)";
    private static final String GROUP = "(male|female|males|females|men|women|man|woman|boys|girls|ladies|gentlemen)";
    private static final String FAITH = "(hindu|muslim|christian|sikh|jain|buddhist|parsi|brahmin|dalit)s?";

    private static final List<Pattern> PATTERNS = List.of(
            // gender: "women only", "women-only", "male candidates", "only men", "gender: male"
            Pattern.compile("\\b" + GROUP + "[\\s-]+" + WANTED + "\\b"),
            Pattern.compile("\\bonly[\\s-]+" + GROUP + "(?![\\w'’])"),
            Pattern.compile("^\\s*(male|female)\\s*$"),
            Pattern.compile("\\bgender\\s*[:=]\\s*" + GROUP + "\\b"),
            // religion and caste
            Pattern.compile("\\b" + FAITH + "[\\s-]+" + WANTED + "\\b"),
            Pattern.compile("\\bonly[\\s-]+" + FAITH + "(?![\\w'’])"),
            Pattern.compile("\\b(religion|caste)\\s*[:=]\\s*\\w+"),
            Pattern.compile("\\b(same|upper|higher)[\\s-]+caste\\b"),
            // marital status and family plans
            Pattern.compile("\\b(married|unmarried|single)[\\s-]+" + WANTED + "\\b"),
            Pattern.compile("^\\s*(married|unmarried)\\s*$"),
            Pattern.compile("\\b(not pregnant|no kids|no children|no family plans)\\b"),
            // disability, sexual orientation, looks
            Pattern.compile("\\b(able[- ]bodied|no disabilit(y|ies)|not (disabled|handicapped))\\b"),
            Pattern.compile("\\b(heterosexual|straight)[\\s-]+" + WANTED + "\\b"),
            Pattern.compile("\\b(fair skin(ned)?|fair complexion|good[- ]looking)\\b"),
            // age in words
            Pattern.compile("\\b(age|aged)\\s*(limit|bar|below|under|up to|upto|max|maximum|[:-]?\\s*" + AGE + "\\b)"),
            Pattern.compile("\\byears? old\\b"),
            Pattern.compile("\\byears? of age\\b"),
            Pattern.compile("\\b(young|youthful)[\\s-]+" + WANTED + "\\b"));

    /** An age as an upper bound or a range in years: only when the text is not about experience at all. */
    private static final List<Pattern> AGE_BOUNDS = List.of(
            Pattern.compile("\\b(under|below|less than|younger than|not more than|not above|max(imum)?|up to|upto)\\s+"
                    + AGE + "\\s*(years?|yrs?|y)\\b" + NOT_EXPERIENCE),
            Pattern.compile("^\\s*(under|below|younger than|not more than|max(imum)?)\\s+" + AGE + "\\s*$"),
            Pattern.compile("\\bbetween\\s+" + AGE + "\\s*(and|to|-)\\s*" + AGE + "\\s*(years?|yrs?|y)\\b" + NOT_EXPERIENCE));
    private static final Pattern EXPERIENCE = Pattern.compile("\\b(experience|exp|tenure|in sales|selling|quota|deals?)\\b");

    private ProtectedTrait() {
    }

    /** The first such phrase in the text, if any. */
    public static Optional<String> phrase(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Optional<String> found = first(PATTERNS, lower);
        return found.isPresent() || EXPERIENCE.matcher(lower).find() ? found : first(AGE_BOUNDS, lower);
    }

    private static Optional<String> first(List<Pattern> patterns, String lower) {
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(lower);
            if (matcher.find()) {
                return Optional.of(matcher.group().strip());
            }
        }
        return Optional.empty();
    }

    /** The message a recruiter or manager sees: what was found and why it cannot be used. */
    public static String problem(String what, String phrase) {
        return what + " is about who a person is (\"" + phrase + "\"), not what they can do. Gender, age, religion,"
                + " caste, marital status, disability and the like cannot be hiring requirements.";
    }
}
