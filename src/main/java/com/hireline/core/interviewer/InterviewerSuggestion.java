package com.hireline.core.interviewer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.hireline.core.profile.Round;

/**
 * Who should run a human round: a ranking in code, no AI, so the reason can be read line by line.
 * <ol>
 *   <li>Role fit: their role matches the round's "run by" (same words, or one contains the other, case ignored).</li>
 *   <li>Skill fit: how many words of their skills appear in what the round checks (short and common words ignored).</li>
 *   <li>Busyness: fewer booked interviews in the coming week first.</li>
 * </ol>
 * The recruiter can pick anyone; the top pick is chosen for them only when its role fits.
 */
public final class InterviewerSuggestion {

    private static final Set<String> IGNORED = Set.of("and", "the", "for", "with", "their", "they", "them", "this",
            "that", "from", "into", "how", "what", "can", "has", "have", "who", "will", "are", "not", "out", "per");

    private InterviewerSuggestion() {
    }

    /**
     * @param roleFits     the round's "run by" matches their role
     * @param sharedWords  their skill words that the round's "what it checks" also uses
     * @param upcoming     their booked interviews in the coming week
     */
    public record Ranked(Interviewer interviewer, boolean roleFits, List<String> sharedWords, int upcoming) {

        /** e.g. "Kavya Menon: Sales manager, matches the round; skills: discovery; 2 interviews in the next 7 days" */
        public String reason() {
            StringBuilder text = new StringBuilder(interviewer.name()).append(": ").append(interviewer.role());
            text.append(roleFits ? ", matches the round" : ", not the role the round asks for");
            if (!sharedWords.isEmpty()) {
                text.append("; skills: ").append(String.join(", ", sharedWords));
            }
            text.append("; ").append(upcoming == 0 ? "no interviews" : upcoming == 1 ? "1 interview" : upcoming + " interviews")
                    .append(" in the next 7 days");
            return text.toString();
        }
    }

    /** Best first; everyone given is ranked (pass the active interviewers). */
    public static List<Ranked> rank(Round round, List<Interviewer> interviewers, Map<Long, Integer> upcoming) {
        Set<String> checks = words(round == null ? null : round.checks());
        List<Ranked> ranked = new ArrayList<>();
        for (Interviewer i : interviewers) {
            List<String> shared = words(i.skills()).stream().filter(checks::contains).toList();
            ranked.add(new Ranked(i, roleFits(round, i), shared, upcoming.getOrDefault(i.id(), 0)));
        }
        ranked.sort(Comparator.comparing((Ranked r) -> !r.roleFits())
                .thenComparing(r -> -r.sharedWords().size())
                .thenComparingInt(Ranked::upcoming)
                .thenComparing(r -> r.interviewer().name()));
        return ranked;
    }

    public static boolean roleFits(Round round, Interviewer interviewer) {
        if (round == null || round.ownerRole() == null || round.ownerRole().isBlank()) {
            return false;
        }
        String wanted = round.ownerRole().strip().toLowerCase(Locale.ROOT);
        String role = interviewer.role().strip().toLowerCase(Locale.ROOT);
        return role.equals(wanted) || role.contains(wanted) || wanted.contains(role);
    }

    private static Set<String> words(String text) {
        if (text == null) {
            return Set.of();
        }
        Set<String> words = new LinkedHashSet<>();
        Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(w -> w.length() > 2 && !IGNORED.contains(w))
                .forEach(w -> words.add(w.endsWith("s") && w.length() > 4 ? w.substring(0, w.length() - 1) : w));
        return words;
    }
}
