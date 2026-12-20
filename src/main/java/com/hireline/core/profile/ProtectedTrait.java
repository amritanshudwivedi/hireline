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
 * Each clause is read on its own; one stating equal chances is skipped, and so is a match describing a market, a place
 * or both genders ("selling to young people", "women-only studios", "male and female candidates"). It is a heuristic,
 * like {@link NotOnACv}: it catches the usual ways of writing such a requirement, not every one.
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
            Pattern.compile("\\b" + GROUP + "(\\s+\\w+){0,2}\\s+(required|needed|wanted|preferred)\\b"),
            Pattern.compile("\\b(preferabl[ey]|preference for|prefer)[\\s:-]+" + GROUP + "\\b"),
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
            Pattern.compile("\\b(young|youthful)[\\s-]+" + WANTED + "\\b"));

    /** An age, in words or as an upper bound or range in years: only in a clause that is not about experience. */
    private static final List<Pattern> AGES = List.of(
            Pattern.compile("\\bage\\s*[:-]?\\s*(limit|bar|below|under|up to|upto|max|maximum|" + AGE + "\\b)"),
            Pattern.compile("\\b(under|below|less than|younger than|not more than|max(imum)?|up to|upto)\\s+" + AGE
                    + "\\s*years? of age\\b"),
            Pattern.compile("\\b(under|below|less than|younger than|not more than|not above|max(imum)?|up to|upto)\\s+"
                    + AGE + "\\s*(years?|yrs?|y)\\b" + NOT_EXPERIENCE),
            Pattern.compile("^\\s*(under|below|younger than|not more than|max(imum)?)\\s+" + AGE + "\\s*$"),
            Pattern.compile("\\bbetween\\s+" + AGE + "\\s*(and|to|-)\\s*" + AGE + "\\s*(years?|yrs?|y)\\b" + NOT_EXPERIENCE));
    /**
     * "Aged 25" or "25 years old" says how old someone is, not who: it counts only when it opens the clause or follows
     * a word for the candidate ("candidates aged 22-28"), never "patients aged 40" or "a 6 years old company".
     */
    private static final List<Pattern> AGE_OF_SOMEONE = List.of(
            Pattern.compile("\\baged\\s*[:-]?\\s*" + AGE + "\\b"),
            Pattern.compile("\\b" + AGE + "\\s*(years?|yrs?)[\\s-]+old\\b"));
    private static final Pattern CANDIDATE = Pattern.compile("\\b(candidates?|applicants?|freshers?|graduates?|you)\\s*$");

    /** A clause stating equal chances ("regardless of gender", "women candidates are encouraged"): never a requirement. */
    private static final Pattern EQUAL_CHANCES = Pattern.compile("\\b(encouraged|welcome[ds]?|regardless|equal opportunit"
            + "(y|ies)|inclusive|any gender|all genders)\\b");
    /** "Only …" turns any clause into a requirement, an equal-chances word in it notwithstanding ("only women can apply"). */
    private static final Pattern ONLY = Pattern.compile("\\bonly\\b");
    /** Just before a match: the trait describes a market or other people ("selling to women", "patients aged 40"). */
    private static final Pattern MARKET_BEFORE = Pattern.compile("\\b(sell(s|ing)?|sold|serv(e|es|ing)|market(s|ing)?"
            + "|customers?|clients?|patients|buyers|users|doctors|audience|segment)\\s+(the\\s+|to\\s+|for\\s+)?(\\w+\\s+)?$");
    /** Just after a match: a place or product, not people ("women-only fitness studios"). */
    private static final Pattern MARKET_AFTER = Pattern.compile("^[\\s-]+(\\w+\\s+)?(studios?|gyms?|clinics?|stores?|salons?"
            + "|hostels?|colleges?|schools?|events?|products?|brands?|segments?|markets?)\\b");
    /** Said not to apply ("no age limit", "without a gender preference"). */
    private static final Pattern NEGATED_BEFORE = Pattern.compile("\\b(no|without|not any|never)\\s+(a\\s+|an\\s+)?$");
    /** Both genders named: inclusive ("male and female candidates"). */
    private static final Pattern BOTH_BEFORE = Pattern.compile("\\b" + GROUP + "\\s+(and|or|&|/)\\s*$");
    /** Clauses: a requirement and a market often share one line ("B2B sales experience, women only"). */
    private static final Pattern CLAUSE = Pattern.compile("[,;()\\[\\]|\\n]|\\.\\s");

    private ProtectedTrait() {
    }

    /** The first such phrase in the text, if any. */
    public static Optional<String> phrase(String text) {
        if (text == null) {
            return Optional.empty();
        }
        for (String clause : CLAUSE.split(text.toLowerCase(Locale.ROOT))) {
            if (clause.isBlank() || EQUAL_CHANCES.matcher(clause).find() && !ONLY.matcher(clause).find()) {
                continue;
            }
            Optional<String> found = first(PATTERNS, clause).or(() -> first(AGES, clause))
                    .or(() -> ageOfTheCandidate(clause));
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private static Optional<String> ageOfTheCandidate(String clause) {
        for (Pattern pattern : AGE_OF_SOMEONE) {
            Matcher matcher = pattern.matcher(clause);
            while (matcher.find()) {
                String before = clause.substring(0, matcher.start());
                if (before.isBlank() || CANDIDATE.matcher(before).find()) {
                    return Optional.of(matcher.group().strip());
                }
            }
        }
        return Optional.empty();
    }

    /** The first match about the candidate: one describing a market, a place or both genders is passed over. */
    private static Optional<String> first(List<Pattern> patterns, String clause) {
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(clause);
            while (matcher.find()) {
                String before = clause.substring(0, matcher.start());
                String after = clause.substring(matcher.end());
                if (!MARKET_BEFORE.matcher(before).find() && !MARKET_AFTER.matcher(after).find()
                        && !BOTH_BEFORE.matcher(before).find() && !NEGATED_BEFORE.matcher(before).find()) {
                    return Optional.of(matcher.group().strip());
                }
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
