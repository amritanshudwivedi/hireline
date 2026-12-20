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
 * Narrow on purpose, like {@link NotOnACv}: "Bachelor's degree", "Single sign-on sales", "Over 50 calls a day",
 * "3+ years in B2B" and "Selling to women's health clinics" are real requirements and must pass. An age is caught
 * only as a bound with nothing after it or with "years old" ("under 28", "below 30 years of age"), never "over 10 years".
 */
public final class ProtectedTrait {

    private static final List<Pattern> PATTERNS = List.of(
            Pattern.compile("\\b(male|female|males|females|gender|sex)\\b"),
            Pattern.compile("^\\s*(men|women|man|woman|boys?|girls?|ladies|lady|gentlemen)\\b"),
            Pattern.compile("\\b(men|women|boys|girls|ladies|gentlemen) only\\b"),
            Pattern.compile("\\bonly (men|women|boys|girls|ladies|gentlemen)\\b"),
            Pattern.compile("\\b(age|aged|ages)\\b"),
            Pattern.compile("\\byears? old\\b"),
            Pattern.compile("\\byears? of age\\b"),
            Pattern.compile("\\b(under|below|above|over|less than|more than|younger than|older than|not more than"
                    + "|max(imum)?|min(imum)?)\\s+\\d{2}\\s*$"),
            Pattern.compile("\\b(young|youthful)\\b"),
            Pattern.compile("\\b(religion|religious|hindu|muslim|christian|sikh|jain|buddhist|parsi)\\b"),
            Pattern.compile("\\b(caste|brahmin|dalit)\\b"),
            Pattern.compile("\\b(marital|married|unmarried|spouse|pregnan(t|cy)|no kids|no children|family planning)\\b"),
            Pattern.compile("\\b(disabled|disability|handicapped)\\b"),
            Pattern.compile("\\b(sexual orientation|gay|lesbian|heterosexual|transgender)\\b"),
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
