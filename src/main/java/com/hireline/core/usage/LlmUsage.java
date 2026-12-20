package com.hireline.core.usage;

import java.math.BigDecimal;

/**
 * One AI call, for the AI usage page: its tokens, what it was for, and its cost.
 *
 * @param outcome     PAID: a valid answer; INVALID: an answer the checks refused (paid for, then retried);
 *                    CACHE_HIT: answered from the cache, no call made: its tokens and cost are what it saved
 * @param candidateId the candidate it was about; null for goal-level calls (intake, profile, agent)
 * @param cost        in dollars; null when the model has no configured price
 */
/** @param goalId the goal of a goal-level call; null for a call about a candidate (their goal is looked up) */
public record LlmUsage(String promptName, Feature feature, String model, Outcome outcome, Long candidateId,
                       Long goalId, long inputTokens, long outputTokens, BigDecimal cost) {

    public enum Outcome { PAID, INVALID, CACHE_HIT }
}
