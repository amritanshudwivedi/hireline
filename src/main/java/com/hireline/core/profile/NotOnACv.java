package com.hireline.core.profile;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Things a CV cannot show: spoken or written communication, fluency in any language, soft skills. A resume only says
 * "English (fluent)", so as a resume must-have it marks good candidates "missing" (the recruiter review, Dec 2026).
 * They belong in the AI interview, where the candidate actually communicates.
 * <p>
 * The phrases are narrow on purpose: "Unified communications sales", "Energy sector sales", "Fluent in SQL"
 * or "Selling to English-speaking markets" are real resume criteria and must pass. Fluency in a language is
 * not: a CV only claims it (a live redraft turned "Fluent Hindi is a must" into a resume must-have), so the
 * interview's communication skill tests it.
 */
public final class NotOnACv {

    /** Languages a recruiter in India would name; "fluent" next to anything else (a tool) is a real skill. */
    private static final String LANGUAGE = "(english|hindi|tamil|telugu|kannada|malayalam|marathi|bengali|bangla"
            + "|gujarati|punjabi|odia|urdu|assamese|arabic|french|german|spanish|mandarin|japanese|languages?)";

    private static final List<Pattern> PATTERNS = List.of(
            Pattern.compile("\\bspoken\\b"),
            Pattern.compile("\\bverbal\\b"),
            Pattern.compile("^\\s*(communication|" + LANGUAGE + ")\\s*$"), // the whole name is just that
            Pattern.compile("\\bcommunication skills?\\b"),
            Pattern.compile("\\b(written|oral|clear|good|strong|excellent|effective) communication\\b"),
            Pattern.compile("\\bfluen(t|cy) (in )?" + LANGUAGE + "\\b"),
            Pattern.compile("\\b" + LANGUAGE + " (fluency|proficiency|skills?|communication|speaker)\\b"),
            Pattern.compile("\\b(excellent|good|strong|clear|fluent|proficient|business|professional|native|written)\\s+"
                    + LANGUAGE + "\\b"),
            Pattern.compile("\\bproficien(t|cy) in " + LANGUAGE + "\\b"),
            Pattern.compile("\\b(bilingual|multilingual)\\b"),
            Pattern.compile("\\bnative speaker\\b"),
            Pattern.compile("\\bsoft skills?\\b"),
            Pattern.compile("\\binterpersonal skills?\\b"),
            // The soft skills prompt v8 names. "Energy" alone is not one: "Energy sector sales" must pass.
            Pattern.compile("\\bconfiden(t|ce)\\b"),
            Pattern.compile("\\battitude\\b"),
            Pattern.compile("\\b(high|positive|great|good) energy\\b"),
            Pattern.compile("\\benergetic\\b"),
            Pattern.compile("\\benthusias(m|tic)\\b"),
            Pattern.compile("\\b(empathy|empathetic)\\b"));

    private NotOnACv() {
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
                return Optional.of(matcher.group());
            }
        }
        return Optional.empty();
    }

}
