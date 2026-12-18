package com.hireline.core.pipeline;

/** The kinds of step from one stage to the next. Each has an assumed pass rate until there is enough data. */
public enum StepKind {
    /** APPLIED → SCREENED */
    SCREENING,
    /** SCREENED → ROUND_1: invited to the AI interview */
    INVITE,
    /** ROUND_1 → ROUND_2: the AI interview */
    AI_INTERVIEW,
    /** ROUND_k → the next round, or the last round → OFFER */
    HUMAN_ROUND,
    /** OFFER → HIRED: the offer is accepted */
    OFFER
}
