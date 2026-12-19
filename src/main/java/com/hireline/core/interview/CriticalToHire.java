package com.hireline.core.interview;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.profile.RoundOwner;

/**
 * Which round checks each critical-to-hire criterion, worked out by code (recruiters cannot change it yet):
 * round 1, the AI interview, if one of its skills comes from the criterion; otherwise the first human round.
 * The result is shown with that round's "what it checks". It is not saved, so it always matches the profile.
 */
public final class CriticalToHire {

    private CriticalToHire() {
    }

    /** @return round number → the critical-to-hire criteria it checks, in profile order; rounds with none left out */
    public static Map<Integer, List<String>> byRound(List<Criterion> criteria, InterviewSpec spec, RoundPlan plan) {
        Map<Integer, List<String>> byRound = new TreeMap<>();
        if (plan == null || plan.size() == 0) {
            return byRound;
        }
        for (Criterion criterion : criteria) {
            if (criterion.importance() == Importance.CRITICAL) {
                byRound.computeIfAbsent(roundFor(criterion.name(), spec, plan), n -> new ArrayList<>()).add(criterion.name());
            }
        }
        return byRound;
    }

    static int roundFor(String criterion, InterviewSpec spec, RoundPlan plan) {
        String name = criterion.strip().toLowerCase(Locale.ROOT);
        boolean inTheAiInterview = spec != null && spec.skills().stream()
                .anyMatch(s -> s.fromCriterion() != null && s.fromCriterion().strip().toLowerCase(Locale.ROOT).equals(name));
        if (inTheAiInterview) {
            return 1;
        }
        for (int n = 1; n <= plan.size(); n++) {
            if (plan.round(n).owner() == RoundOwner.HUMAN) {
                return n;
            }
        }
        return 1; // a plan with no human round: only the AI interview is left
    }
}
