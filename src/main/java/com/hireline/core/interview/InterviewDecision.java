package com.hireline.core.interview;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.hireline.core.profile.Importance;

/**
 * The interview rule from CLAUDE.md, in code (design rule 1: the AI rates, code decides):
 * any must-have skill below 3 → reject; all skills 3 or above with average 4 or more → advance;
 * else borderline. Two safety additions:
 * <ul>
 *   <li>A score whose quote was not found in the candidate's messages does not count. An uncounted
 *       must-have can never cause a reject, and an interview with any uncounted skill cannot advance.</li>
 *   <li>A skill a time or turn limit cut off ("not reached") has no score: it can never cause a reject,
 *       and the interview cannot advance. A must-have the candidate did reach still rejects below 3.</li>
 *   <li>A suspected manipulation attempt can never advance; a person reads the transcript.</li>
 * </ul>
 * The result is a recommendation; nobody is moved by it.
 */
public final class InterviewDecision {

    private InterviewDecision() {
    }

    public record Result(Decision decision, List<String> reasons) {
    }

    public static Result decide(List<SkillScore> scores, boolean manipulationSuspected) {
        List<String> reasons = new ArrayList<>();
        for (SkillScore s : scores) {
            if (s.importance() == Importance.MUST && s.countedScore() != null && s.countedScore() < 3) {
                reasons.add("Must-have below 3: " + s.skill() + " (" + s.score() + ")");
            }
        }
        if (!reasons.isEmpty()) {
            return new Result(Decision.REJECT, reasons);
        }
        List<String> notReached = scores.stream().filter(SkillScore::notReached).map(SkillScore::skill).toList();
        if (!notReached.isEmpty()) {
            reasons.add("Not reached before the interview hit its limit: " + String.join(", ", notReached) + ".");
        }
        List<String> uncounted = scores.stream().filter(s -> !s.notReached() && s.countedScore() == null)
                .map(SkillScore::skill).toList();
        if (!uncounted.isEmpty()) {
            reasons.add("Evidence not found for: " + String.join(", ", uncounted) + ". A person should read the transcript.");
        }
        boolean allAtLeast3 = scores.stream().map(SkillScore::countedScore).filter(Objects::nonNull).allMatch(s -> s >= 3);
        double average = scores.stream().map(SkillScore::countedScore).filter(Objects::nonNull)
                .mapToInt(Integer::intValue).average().orElse(0);
        boolean meetsBar = notReached.isEmpty() && uncounted.isEmpty() && allAtLeast3 && average >= 4;
        if (meetsBar && manipulationSuspected) {
            reasons.add("Scores meet the bar, but the candidate may have tried to instruct the AI.");
            return new Result(Decision.BORDERLINE, reasons);
        }
        if (meetsBar) {
            reasons.add("All skills 3 or above, average " + String.format("%.1f", average) + ".");
            return new Result(Decision.ADVANCE, reasons);
        }
        if (notReached.isEmpty() && uncounted.isEmpty()) {
            reasons.add(allAtLeast3 ? "Average " + String.format("%.1f", average) + " is below 4."
                    : "A nice-to-have skill is below 3.");
        }
        if (manipulationSuspected) {
            reasons.add("The candidate may have tried to instruct the AI.");
        }
        return new Result(Decision.BORDERLINE, reasons);
    }
}
