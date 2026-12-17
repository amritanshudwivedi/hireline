package com.hireline.core.candidate;

/** Hiring pipeline stages. The rules for moving between them come in phase 5. */
public enum Stage {
    APPLIED,
    SCREENED,
    AI_INTERVIEW,
    ROUND_2,
    FINAL,
    OFFER,
    HIRED,
    REJECTED
}
