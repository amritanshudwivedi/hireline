package com.hireline.core.candidate;

/**
 * Hiring pipeline stages. The rounds after screening come from the candidate's round plan
 * (3 to 7 rounds), so only ROUND_1 to ROUND_n of that plan are used. {@link StageRules} decides the moves.
 */
public enum Stage {
    APPLIED,
    SCREENED,
    ROUND_1, ROUND_2, ROUND_3, ROUND_4, ROUND_5, ROUND_6, ROUND_7,
    OFFER,
    HIRED,
    REJECTED;

    /** The round number for ROUND_n, otherwise 0. */
    public int roundNumber() {
        return name().startsWith("ROUND_") ? Integer.parseInt(name().substring(6)) : 0;
    }

    public boolean isRound() {
        return roundNumber() > 0;
    }

    public static Stage round(int number) {
        return valueOf("ROUND_" + number);
    }
}
