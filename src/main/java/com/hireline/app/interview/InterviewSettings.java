package com.hireline.app.interview;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Limits code enforces, whatever the AI or the candidate does.
 *
 * @param maxCandidateTurns the interview ends after this many candidate messages
 * @param maxDuration       ... or this long after it started
 * @param linkValidFor      an unused link expires after this
 */
@ConfigurationProperties("hireline.interview")
public record InterviewSettings(String rubricVersion, int maxCandidateTurns, Duration maxDuration,
                                Duration linkValidFor) {
}
