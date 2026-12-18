package com.hireline.core.interview;

/**
 * Code owns the interview script; the AI buyer only phrases each line.
 * The stage follows from how many messages the candidate has sent, so the conversation
 * always moves through discovery, two objections and a close, whatever the candidate says.
 */
public enum InterviewStage {
    OPENING,
    DISCOVERY,
    OBJECTION_PRICE,
    OBJECTION_TIMING,
    CLOSING;

    /** The stage of the buyer's reply after the candidate's n-th message (n ≥ 1), for a 10-turn interview. */
    public static InterviewStage afterCandidateMessage(int n, int maxTurns) {
        double progress = (double) n / maxTurns;
        if (progress <= 0.3) {
            return DISCOVERY;
        }
        if (progress <= 0.5) {
            return OBJECTION_PRICE;
        }
        if (progress <= 0.7) {
            return OBJECTION_TIMING;
        }
        return CLOSING;
    }
}
