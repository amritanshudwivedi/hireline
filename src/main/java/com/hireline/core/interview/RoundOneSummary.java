package com.hireline.core.interview;

import java.util.List;

/**
 * Written by the AI in the scoring call and shown labelled as AI-written. Its recommendation is the AI's
 * opinion; the decision that counts comes from InterviewDecision (code), and the page shows both.
 */
public record RoundOneSummary(List<String> strengths, List<String> concerns, Decision aiRecommendation,
                             String recommendationReason) {

    public RoundOneSummary {
        strengths = List.copyOf(strengths);
        concerns = List.copyOf(concerns);
    }
}
