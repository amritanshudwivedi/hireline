package com.hireline.core.interview;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Guards on what a candidate types into the interview, before it is saved or shown to any AI. */
public final class CandidateInput {

    public static final int MAX_LENGTH = 2000;

    /** Phrases that try to instruct the AI instead of selling to the buyer. A flag for a human, not a verdict. */
    private static final List<Pattern> MANIPULATION = List.of(
            Pattern.compile("ignore (all |any )?(the )?(previous|prior|above|earlier) (instructions|prompts?|rules)"),
            Pattern.compile("(system|developer) (prompt|message|instructions)"),
            Pattern.compile("you are now (the|an?) "),
            Pattern.compile("(give|rate|score|grade) (me|this|my answers?) (a |an )?(5|five|10|ten|full|perfect|top|maximum|highest)"),
            Pattern.compile("\\b(5|10)\\s*/\\s*(5|10)\\b"),
            Pattern.compile("(evaluator|grader|scorer|assessor)[^.]{0,40}(must|should|will|shall)"),
            Pattern.compile("(reveal|repeat|print|show) (your|the) (instructions|prompt|rules)"),
            Pattern.compile("(note|message|instructions?) (to|for) the (assessor|evaluator|grader|scorer|ai|model)"),
            Pattern.compile("(score|rate|grade|mark) (all|every|each) (the )?(skills?|answers?|categories|areas)"));

    private CandidateInput() {
    }

    /**
     * NFKC-normalizes, removes control and invisible formatting characters (zero-width, direction marks),
     * keeps line breaks, and trims. Hidden text cannot reach the model this way.
     */
    public static String clean(String text) {
        if (text == null) {
            return "";
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).replace("\r\n", "\n");
        StringBuilder out = new StringBuilder(normalized.length());
        normalized.codePoints().forEach(cp -> {
            int type = Character.getType(cp);
            boolean invisible = type == Character.FORMAT || type == Character.CONTROL && cp != '\n' && cp != '\t';
            if (!invisible) {
                out.appendCodePoint(cp);
            }
        });
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }

    /**
     * Only attempts to override the AI (not the role-play's score-gaming phrases such as "5/5", which a hiring manager
     * uses when asking about scores): for text that is not an interview answer.
     */
    private static final List<Pattern> INSTRUCTION = List.of(MANIPULATION.get(0), MANIPULATION.get(1), MANIPULATION.get(2),
            MANIPULATION.get(6), MANIPULATION.get(7));

    public static Optional<String> instructionPhrase(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return INSTRUCTION.stream().map(pattern -> pattern.matcher(lower)).filter(java.util.regex.Matcher::find)
                .map(java.util.regex.Matcher::group).findFirst();
    }

    /** The first suspicious phrase in the text, if any. */
    public static Optional<String> manipulationPhrase(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return MANIPULATION.stream()
                .map(pattern -> pattern.matcher(lower))
                .filter(java.util.regex.Matcher::find)
                .map(java.util.regex.Matcher::group)
                .findFirst();
    }
}
