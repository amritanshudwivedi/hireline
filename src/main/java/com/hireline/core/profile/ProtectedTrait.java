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
 * Narrow on purpose, like {@link NotOnACv}: "Bachelor's degree", "Man management", "Selling disability insurance",
 * "Selling to young professionals", "Over 50 calls a day", "Managed a team of over 10" and "Under 10 years in B2B"
 * are real requirements and must pass. An age is caught as an upper bound or a range in years that is not
 * experience ("below 30 years", "max 28 yrs", "between 22 and 28 years"), or with an age word.
 */
public final class ProtectedTrait {

    /** An age a hiring ad would name (18 to 59), not a count of years of experience or of anything else. */
    private static final String AGE = "(1[89]|[2-5]\\d)";
    private static final String NOT_EXPERIENCE = "(?!\\s*(\\+|of\\b|in\\b|exp|experience|selling|sales))";

    private static final List<Pattern> PATTERNS = List.of(
            // gender
            Pattern.compile("\\b(male|female|males|females|gender)\\b"),
            Pattern.compile("\\b(men|women|man|woman|boys|girls|ladies|gentlemen) (only|candidates?|applicants?|preferred)\\b"),
            Pattern.compile("\\bonly (men|women|boys|girls|ladies|gentlemen)\\b"),
            // age: an upper bound or a range in years, or the word with a number or a limit
            Pattern.compile("\\b(age|aged)\\s*(limit|bar|group|below|under|between|up to|upto|max|maximum|[:-]?\\s*" + AGE + "\\b)"),
            Pattern.compile("\\byears? old\\b"),
            Pattern.compile("\\byears? of age\\b"),
            Pattern.compile("\\b(under|below|less than|younger than|not more than|not above|max(imum)?|up to|upto)\\s+"
                    + AGE + "\\s*(years?|yrs?|y)\\b" + NOT_EXPERIENCE),
            Pattern.compile("\\b(under|below|younger than|not more than|max(imum)?)\\s+" + AGE + "\\s*$"),
            Pattern.compile("\\bbetween\\s+" + AGE + "\\s*(and|to|-)\\s*" + AGE + "\\s*(years?|yrs?|y)\\b" + NOT_EXPERIENCE),
            Pattern.compile("\\b(young|youthful) (candidates?|applicants?|people|men|women|boys|girls|graduates only)\\b"),
            // religion and caste
            Pattern.compile("\\b(religion|caste)\\b"),
            Pattern.compile("\\b(hindu|muslim|christian|sikh|jain|buddhist|parsi|brahmin|dalit)s? (only|candidates?|applicants?|preferred)\\b"),
            // marital status and family plans
            Pattern.compile("\\b(marital|married|unmarried|spouse|pregnan(t|cy)|no kids|no children|family planning)\\b"),
            // disability and sexual orientation
            Pattern.compile("\\b(able[- ]bodied|no disabilit(y|ies)|not (disabled|handicapped))\\b"),
            Pattern.compile("\\b(sexual orientation|heterosexual)\\b"),
            // looks
            Pattern.compile("\\b(fair skin(ned)?|fair complexion|good[- ]looking)\\b"));

    private ProtectedTrait() {
    }

    /** The first such phrase in the text, if any. */
    public static Optional<String> phrase(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (Pattern pattern : PATTERNS) {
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
