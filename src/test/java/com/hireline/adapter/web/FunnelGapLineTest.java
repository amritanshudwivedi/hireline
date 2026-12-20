package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hireline.core.pipeline.Funnel;
import com.hireline.core.pipeline.StepKind;

/** The dashboard funnel's one line while short: alternatives at the top of the funnel, and where the rates come from. */
class FunnelGapLineTest {

    static final Map<StepKind, Double> ASSUMED = Map.of(StepKind.SCREENING, 0.5, StepKind.INVITE, 1.0,
            StepKind.AI_INTERVIEW, 0.5, StepKind.HUMAN_ROUND, 0.5, StepKind.OFFER, 0.8);

    @Test
    void nobodyYetNeedsApplicantsOrScreenedCandidatesFromAssumedRates() {
        Funnel.Forecast fc = Funnel.forecast(2, 3, List.of(), ASSUMED, 10);
        // Rate to hire from screened: 1 × 0.5 × 0.5 × 0.5 × 0.8 = 0.1, so 20 screened; from applied, half that rate.
        assertThat(DashboardController.gapAlternatives(fc)).isEqualTo(
                "To reach 2 hires you'd need about 40 more applicants, or about 20 more screened candidates (from assumed rates).");
    }

    @Test
    void onTrackHasNoLine() {
        Funnel.Forecast fc = Funnel.forecast(0, 3, List.of(), ASSUMED, 10);
        assertThat(DashboardController.gapAlternatives(fc)).isNull();
    }
}
