package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hireline.core.candidate.Stage;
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

    /** The headline in whole people: nobody yet, so nothing more is expected and all of the target is short. */
    @Test
    void outlookSpellsOutThePartsInWholePeople() {
        assertThat(DashboardController.outlook(Funnel.forecast(2, 3, List.of(), ASSUMED, 10)))
                .isEqualTo("0 hired, about 0 more expected from people already in the pipeline, so about 2 short of 2");
        assertThat(DashboardController.outlook(Funnel.forecast(0, 3, List.of(), ASSUMED, 10)))
                .isEqualTo("0 hired, about 0 more expected from people already in the pipeline, so on track for 0");
    }

    /** 5 hired and 10 applicants at 5% each: 5.5 expected, shown as 5 hired and "about 0–1 more", 15 short of 20. */
    @Test
    void aFractionShowsAsTheWholeNumbersAroundIt() {
        List<Funnel.Path> paths = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            paths.add(new Funnel.Path(Stage.HIRED, List.of()));
        }
        for (int i = 0; i < 10; i++) {
            paths.add(new Funnel.Path(Stage.APPLIED, List.of()));
        }
        assertThat(DashboardController.outlook(Funnel.forecast(20, 3, paths, ASSUMED, 10)))
                .isEqualTo("5 hired, about 0–1 more expected from people already in the pipeline, so about 15 short of 20");
    }

    @Test
    void onTrackHasNoLine() {
        Funnel.Forecast fc = Funnel.forecast(0, 3, List.of(), ASSUMED, 10);
        assertThat(DashboardController.gapAlternatives(fc)).isNull();
    }
}
