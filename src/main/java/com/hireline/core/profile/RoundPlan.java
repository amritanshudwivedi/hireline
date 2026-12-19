package com.hireline.core.profile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.hireline.core.candidate.Stage;

/**
 * The rounds after screening, drafted by the AI with the role profile and approved with it.
 * Round 1 is always the AI interview; every later round is run by a person.
 */
public record RoundPlan(List<Round> rounds) {

    public static final int MIN_ROUNDS = 3;
    public static final int MAX_ROUNDS = 7;
    public static final int DEFAULT_ROUNDS = 3;
    public static final int MAX_NAME = 60;
    public static final int MAX_CHECKS = 300;

    public RoundPlan {
        rounds = rounds == null ? List.of() : List.copyOf(rounds);
    }

    public int size() {
        return rounds.size();
    }

    /** Round number n, counted from 1. */
    public Round round(int number) {
        return rounds.get(number - 1);
    }

    /** A plain stage name: "Round 2: Deal review", "Screened". A round past this plan is "Round N". */
    public String label(Stage stage) {
        if (stage.isRound()) {
            int n = stage.roundNumber();
            return n <= rounds.size() ? "Round " + n + ": " + round(n).name() : "Round " + n;
        }
        String name = stage.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /**
     * Round 1's "what it checks" always comes from the interview rubric, so the plan never claims
     * the AI interview tests something it does not.
     */
    public RoundPlan withRoundOneChecks(String rubricChecks) {
        if (rounds.isEmpty()) {
            return this;
        }
        List<Round> copy = new ArrayList<>(rounds);
        Round first = copy.getFirst();
        copy.set(0, new Round(first.name(), first.owner(), null, rubricChecks));
        return new RoundPlan(copy);
    }

    /** Every problem at once, in words a recruiter can act on. Empty means the plan is valid. */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (rounds.size() < MIN_ROUNDS || rounds.size() > MAX_ROUNDS) {
            problems.add("Plan " + MIN_ROUNDS + " to " + MAX_ROUNDS + " rounds (now " + rounds.size() + ").");
        }
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < rounds.size(); i++) {
            Round round = rounds.get(i);
            String label = "Round " + (i + 1);
            if (i == 0 && round.owner() != RoundOwner.AI) {
                problems.add("Round 1 must be the AI interview.");
            }
            if (i > 0 && round.owner() != RoundOwner.HUMAN) {
                problems.add(label + " must be run by a person: there is only one AI interview.");
            }
            if (round.name().isBlank()) {
                problems.add(label + " needs a name.");
            } else if (round.name().length() > MAX_NAME) {
                problems.add(label + ": name is longer than " + MAX_NAME + " characters.");
            } else if (!seen.add(round.name().toLowerCase(Locale.ROOT))) {
                problems.add("'" + round.name() + "' is listed twice.");
            }
            if (round.owner() == RoundOwner.HUMAN) {
                if (round.ownerRole().isBlank()) {
                    problems.add(label + " needs the role of who runs it, e.g. Sales manager.");
                } else if (round.ownerRole().length() > MAX_NAME) {
                    problems.add(label + ": role is longer than " + MAX_NAME + " characters.");
                }
                if (round.checks().isBlank()) {
                    problems.add(label + " needs what it checks.");
                } else if (round.checks().length() > MAX_CHECKS) {
                    problems.add(label + ": 'what it checks' is longer than " + MAX_CHECKS + " characters.");
                }
            }
        }
        return problems;
    }
}
