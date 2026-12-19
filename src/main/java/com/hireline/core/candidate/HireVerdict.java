package com.hireline.core.candidate;

/** The interviewer's own verdict on their round. A person's call: the AI never sets or suggests it. */
public enum HireVerdict {
    STRONG_HIRE("Strong hire"),
    WEAK_HIRE("Weak hire"),
    NO_HIRE("Do not hire");

    private final String label;

    HireVerdict(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
