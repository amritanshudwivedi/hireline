package com.hireline.core.profile;

public enum Importance {
    /** Deal-breaker: a resume without it goes to the bottom. */
    MUST("Must-have"),
    /** Adds to the score when present. */
    NICE("Nice-to-have"),
    /**
     * A must-have a CV cannot prove (communication, a language, a soft skill): kept on the profile so nobody
     * forgets it, but never read from the resume and never in the score or rank. An interview round checks it
     * (see CriticalToHire), and the recruiter decides on the result.
     */
    CRITICAL("Critical-to-hire");

    private final String label;

    Importance(String label) {
        this.label = label;
    }

    /** What the pages call it. */
    public String label() {
        return label;
    }

    /** Read from the resume and scored: everything but critical-to-hire. */
    public boolean isResumeCheck() {
        return this != CRITICAL;
    }
}
