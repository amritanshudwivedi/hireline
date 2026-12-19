package com.hireline.core.pipeline;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.ResumeFact;
import com.hireline.core.scoring.ResumeScore;
import com.hireline.core.scoring.ResumeScorer;

/**
 * "Lower the bar": for each must-have, how many more people would meet the bar if it were a nice-to-have.
 * Pure: re-scores saved facts with the normal scoring rules, no AI (design rule 2). A score's points do not
 * depend on importance, so relaxing a must-have changes only whether all must-haves are met.
 * The bar: all must-haves met and score at or above {@code barScore} (the screening "advance" rule).
 */
public final class MustHaveRelaxation {

    private MustHaveRelaxation() {
    }

    /**
     * @param who the pool positions of people who do not meet the bar now and would with this criterion
     *            as a nice-to-have
     */
    public record Option(String criterion, List<Integer> who) {
        public Option {
            who = List.copyOf(who);
        }

        public int added() {
            return who.size();
        }
    }

    /**
     * The criteria and interview spec with {@code criterion} relaxed, or empty if it cannot be: it is not a
     * must-have, it is the last one, or it would leave the AI interview without a must-have skill.
     */
    public static Optional<Relaxed> relax(List<Criterion> criteria, InterviewSpec spec, String criterion) {
        boolean isMust = criteria.stream().anyMatch(c -> c.name().equals(criterion) && c.importance() == Importance.MUST);
        long musts = criteria.stream().filter(c -> c.importance() == Importance.MUST).count();
        if (!isMust || musts < 2) {
            return Optional.empty();
        }
        InterviewSpec relaxedSpec = spec == null ? null : spec.relaxingCriterion(criterion);
        if (relaxedSpec != null && relaxedSpec.skills().stream().noneMatch(s -> s.importance() == Importance.MUST)) {
            return Optional.empty();
        }
        List<Criterion> relaxed = criteria.stream()
                .map(c -> c.name().equals(criterion) ? new Criterion(c.name(), Importance.NICE, c.weight(), c.reason()) : c)
                .toList();
        return Optional.of(new Relaxed(relaxed, relaxedSpec));
    }

    public record Relaxed(List<Criterion> criteria, InterviewSpec spec) {
    }

    public static boolean meetsBar(List<Criterion> criteria, List<ResumeFact> facts, double barScore) {
        ResumeScore score = ResumeScorer.score(criteria, facts);
        return score.mustHavesMet() && score.score() >= barScore;
    }

    /**
     * Every must-have that can be relaxed ({@link #relax}) and adds at least one person, most added first.
     *
     * @param pool the facts of each person who could be reconsidered
     */
    public static List<Option> options(List<Criterion> criteria, InterviewSpec spec, List<List<ResumeFact>> pool,
                                       double barScore) {
        List<Criterion> mustHaves = criteria.stream().filter(c -> c.importance() == Importance.MUST).toList();
        List<Integer> below = IntStream.range(0, pool.size())
                .filter(i -> !meetsBar(criteria, pool.get(i), barScore)).boxed().toList();
        List<Option> options = new ArrayList<>();
        for (Criterion mustHave : mustHaves) {
            Optional<Relaxed> relaxable = relax(criteria, spec, mustHave.name());
            if (relaxable.isEmpty()) {
                continue;
            }
            List<Criterion> relaxed = relaxable.get().criteria();
            List<Integer> who = below.stream().filter(i -> meetsBar(relaxed, pool.get(i), barScore)).toList();
            if (!who.isEmpty()) {
                options.add(new Option(mustHave.name(), who));
            }
        }
        options.sort(Comparator.comparingInt(Option::added).reversed());
        return List.copyOf(options);
    }
}
