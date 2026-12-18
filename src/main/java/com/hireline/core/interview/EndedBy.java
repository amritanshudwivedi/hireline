package com.hireline.core.interview;

/** Who ended the interview. Only a limit can leave a skill "not reached"; a candidate who stops chose to. */
public enum EndedBy {
    CANDIDATE, TURN_LIMIT, TIME_LIMIT;

    public boolean isLimit() {
        return this != CANDIDATE;
    }
}
