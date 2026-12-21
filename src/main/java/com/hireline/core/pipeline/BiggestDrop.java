package com.hireline.core.pipeline;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.hireline.core.interview.SkillScore;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

/**
 * Where the funnel loses the most people, and the most common reason there, from saved data with no AI. The
 * dashboard's "Biggest drop" card and the pipeline agent's get_biggest_drop share it (app/pipeline DropReport).
 */
public final class BiggestDrop {

    /** Fewer decisions than this at a step say too little to call it the biggest drop. */
    public static final int MIN_DECISIONS = 3;

    /**
     * When even the lowest step moves at least this share on, no step is a real drop: the dashboard says "No big drop"
     * rather than "only 86% move on" (21 Dec, from the user, on the Account Executive demo goal).
     */
    public static final double HEALTHY = 0.8;

    private BiggestDrop() {
    }

    /** How many of a group share one reason, e.g. 6 of 8 rejected missed the same must-have. */
    public record Count(String what, int count, int of) {
    }

    /**
     * The step with the lowest share of people moving on, among steps with at least {@link #MIN_DECISIONS}
     * decisions, from what happened (passed ÷ decided), not the assumed rates; the earlier step wins a tie.
     */
    public static Optional<Funnel.Step> pick(List<Funnel.Step> steps) {
        return steps.stream().filter(s -> s.decided() >= MIN_DECISIONS)
                .min(Comparator.comparingDouble(BiggestDrop::observed));
    }

    /** passed ÷ decided at this step (what happened, whatever rate the forecast uses). */
    public static double observed(Funnel.Step step) {
        return step.decided() == 0 ? 1.0 : (double) step.passed() / step.decided();
    }

    /**
     * The must-have the people rejected at a step missed most often. Met means a verified YES, as scoring counts
     * it; a must-have never read for them is not counted as missed.
     *
     * @param rejected each rejected person's saved facts
     */
    public static Optional<Count> mostMissedMustHave(List<String> mustHaves, List<List<ResumeFact>> rejected) {
        Map<String, Integer> missed = new LinkedHashMap<>();
        for (String mustHave : mustHaves) {
            int count = (int) rejected.stream().filter(facts -> facts.stream()
                    .anyMatch(f -> f.criterion().equalsIgnoreCase(mustHave) && !(f.match() == Match.YES && f.quoteVerified())))
                    .count();
            if (count > 0) {
                missed.put(mustHave, count);
            }
        }
        return top(missed, rejected.size());
    }

    /**
     * The AI interview skill most often scored below 3 (as the rule counts a score: with verified evidence) among
     * the people rejected after it.
     */
    public static Optional<Count> weakestSkill(List<List<SkillScore>> rejected) {
        Map<String, Integer> weak = new LinkedHashMap<>();
        for (List<SkillScore> scores : rejected) {
            scores.stream().filter(s -> s.countedScore() != null && s.countedScore() < 3).map(SkillScore::skill)
                    .distinct().forEach(skill -> weak.merge(skill, 1, Integer::sum));
        }
        return top(weak, rejected.size());
    }

    private static Optional<Count> top(Map<String, Integer> counts, int of) {
        return counts.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue()
                        .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .map(e -> new Count(e.getKey(), e.getValue(), of));
    }
}
