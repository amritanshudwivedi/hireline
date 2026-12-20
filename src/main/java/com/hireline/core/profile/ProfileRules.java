package com.hireline.core.profile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Locale;
import java.util.Set;


/**
 * The rules a role profile must meet, whether drafted by the AI or edited by a recruiter.
 * Returns every problem at once, in words a recruiter can act on.
 */
public final class ProfileRules {

    public static final int MIN_WEIGHT = 1;
    public static final int MAX_WEIGHT = 10;

    private ProfileRules() {
    }

    /**
     * Must-haves a CV cannot show (spoken English, fluency, soft skills) are critical-to-hire instead, and
     * critical-to-hire is only for those. Checked on save and on approve.
     */
    public static List<String> mustHavesACvCanShow(List<Criterion> criteria) {
        List<String> problems = new ArrayList<>();
        for (Criterion criterion : criteria) {
            var phrase = NotOnACv.phrase(criterion.name());
            if (criterion.importance() == Importance.MUST && phrase.isPresent()) {
                problems.add("'" + criterion.name() + "' cannot be a resume must-have: a CV cannot show it (\""
                        + phrase.get() + "\"). Mark it critical-to-hire: an interview round checks it instead.");
            }
            if (criterion.importance() == Importance.CRITICAL && phrase.isEmpty()) {
                problems.add("'" + criterion.name() + "' is something a CV can show: make it a must-have or a"
                        + " nice-to-have. Critical-to-hire is for what only an interview can check, such as"
                        + " communication or a language.");
            }
        }
        return problems;
    }

    /** A requirement about who a person is (gender, age, religion, …) is never allowed. Checked on save and on approve. */
    public static List<String> protectedTraits(List<Criterion> criteria) {
        List<String> problems = new ArrayList<>();
        for (Criterion criterion : criteria) {
            ProtectedTrait.phrase(criterion.name()).ifPresent(phrase ->
                    problems.add(ProtectedTrait.problem("'" + criterion.name() + "'", phrase)));
        }
        return problems;
    }

    /**
     * Nor is it checked in an interview round, scored as an interview skill or told to the candidate in the interview's
     * text. Checked when the recruiter saves and approves (ReviewRoleProfile), not on the AI's draft, which the recruiter
     * reviews first: an AI repeating the manager's wording there should not fail the whole draft.
     */
    public static List<String> protectedTraitsIn(RoundPlan plan, com.hireline.core.interview.InterviewSpec spec) {
        List<String> problems = new ArrayList<>();
        if (plan != null) {
            for (Round round : plan.rounds()) {
                ProtectedTrait.phrase(round.name() + ". " + round.checks()).ifPresent(phrase ->
                        problems.add(ProtectedTrait.problem("Round '" + round.name() + "'", phrase)));
            }
        }
        if (spec != null) {
            for (var skill : spec.skills()) {
                ProtectedTrait.phrase(skill.name() + ". " + skill.description()).ifPresent(phrase ->
                        problems.add(ProtectedTrait.problem("Interview skill '" + skill.name() + "'", phrase)));
            }
            List<String> texts = new ArrayList<>(List.of(spec.scenario(), spec.candidateBrief(), spec.opening()));
            texts.addAll(spec.stageGoals().values());
            texts.addAll(spec.fallbacks().values());
            texts.stream().filter(java.util.Objects::nonNull).map(ProtectedTrait::phrase).flatMap(Optional::stream)
                    .findFirst().ifPresent(phrase -> problems.add(ProtectedTrait.problem("The interview's text", phrase)));
        }
        return problems;
    }

    /** @return problems found; empty means the draft is valid */
    public static List<String> check(ProfileDraft draft) {
        List<String> problems = new ArrayList<>();

        if (draft.role() == null || draft.role().isBlank()) {
            problems.add("Role is required.");
        }
        if (draft.targetHires() == null || draft.targetHires() < 1) {
            problems.add("Target hires must be at least 1.");
        }
        if (draft.criteria().isEmpty()) {
            problems.add("Add at least one criterion.");
        } else if (draft.criteria().stream().noneMatch(c -> c.importance() == Importance.MUST)) {
            problems.add("At least one criterion must be a must-have.");
        }
        problems.addAll(mustHavesACvCanShow(draft.criteria()));
        problems.addAll(protectedTraits(draft.criteria()));
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < draft.criteria().size(); i++) {
            Criterion c = draft.criteria().get(i);
            if (c.name().isBlank()) {
                problems.add("Criterion " + (i + 1) + " needs a name.");
                continue;
            }
            if (c.weight() < MIN_WEIGHT || c.weight() > MAX_WEIGHT) {
                problems.add("'" + c.name() + "': weight must be between " + MIN_WEIGHT + " and " + MAX_WEIGHT + ".");
            }
            if (!seen.add(c.name().toLowerCase(Locale.ROOT))) {
                problems.add("'" + c.name() + "' is listed twice.");
            }
        }
        if (draft.roundPlan() == null) {
            problems.add("Add a round plan.");
        } else {
            problems.addAll(draft.roundPlan().problems());
        }
        if (draft.interviewSpec() != null) {
            problems.addAll(draft.interviewSpec().problems());
        }
        return problems;
    }
}
