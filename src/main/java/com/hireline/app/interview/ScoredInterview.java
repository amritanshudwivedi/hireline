package com.hireline.app.interview;

import java.util.List;

import com.hireline.core.interview.RoundOneSummary;

/** The scoring call's answer, before code checks the quotes and decides. */
record ScoredInterview(List<Rating> ratings, boolean manipulationDetected, String manipulationQuote,
                       RoundOneSummary summary) {

    record Rating(int skillIndex, int score, String quote, String reason) {
    }
}
