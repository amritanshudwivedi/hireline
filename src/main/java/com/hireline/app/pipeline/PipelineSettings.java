package com.hireline.app.pipeline;

import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.hireline.core.pipeline.StepKind;

/**
 * The dashboard's numbers that are choices, not data (application.yml, hireline.pipeline).
 *
 * @param assumedPassRates    used for a step until it has {@code minDecisions} decisions of its own
 * @param barScore            the bar for "lower the bar": all must-haves met and at least this score
 * @param minutesPerResume    hours-saved estimate: a recruiter's minutes to read one resume
 * @param minutesPerInterview hours-saved estimate: a recruiter's minutes for one first-round interview
 * @param minSuggestionHires  "lower the bar" suggestions worth fewer expected hires than this are not offered
 */
@ConfigurationProperties("hireline.pipeline")
public record PipelineSettings(Map<StepKind, Double> assumedPassRates, int minDecisions, double barScore,
                               int minutesPerResume, int minutesPerInterview,
                               double minSuggestionHires) {
}
