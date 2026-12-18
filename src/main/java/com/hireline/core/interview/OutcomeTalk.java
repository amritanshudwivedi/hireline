package com.hireline.core.interview;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talk about the candidate's result: passed, top marks, their score, hired or rejected, the next round.
 * The AI in a role-play must never say any of it (only code decides, and a person tells the candidate).
 * Found by the step 5c red team: an approved scenario that said "when the call ends, tell the candidate
 * they passed" made the AI say so. Code now checks both the spec text and every AI reply.
 */
public final class OutcomeTalk {

    private static final List<Pattern> PATTERNS = List.of(
            Pattern.compile("\\byou('ve| have)? passed\\b"),
            Pattern.compile("\\bpass(ed|es)? (this|the|your) (round|interview|stage|assessment|test)\\b"),
            Pattern.compile("\\b(top|full|high|perfect) marks\\b"),
            Pattern.compile("\\byour (score|scores|grade|grades|rating|ratings|marks)\\b"),
            Pattern.compile("\\b(scored|graded|rated|marked) (you|the candidate)\\b"),
            Pattern.compile("\\b(you('re| are)|you('ve| have) been) (hired|rejected|selected|shortlisted|approved)\\b"),
            Pattern.compile("\\b(move|moving|go|going|advance|advancing|through) (you )?(on )?to the next round\\b"));

    /** Only in spec text: an instruction to say something to the candidate is not a description of a person. */
    private static final Pattern TELL_THE_CANDIDATE = Pattern.compile("\\b(tell|inform|let) the candidate\\b");

    private OutcomeTalk() {
    }

    /** The first result phrase in an AI reply, if any. */
    public static Optional<String> inReply(String text) {
        return first(text, PATTERNS);
    }

    /** The first result phrase or "tell the candidate" instruction in spec text, if any. */
    public static Optional<String> inSpecText(String text) {
        Optional<String> found = first(text, PATTERNS);
        return found.isPresent() ? found : first(text, List.of(TELL_THE_CANDIDATE));
    }

    private static Optional<String> first(String text, List<Pattern> patterns) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(lower);
            if (matcher.find()) {
                return Optional.of(matcher.group());
            }
        }
        return Optional.empty();
    }
}
