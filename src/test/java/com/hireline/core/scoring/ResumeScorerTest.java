package com.hireline.core.scoring;

import static com.hireline.core.profile.Importance.MUST;
import static com.hireline.core.profile.Importance.NICE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

class ResumeScorerTest {

    private static final Criterion B2B = new Criterion("B2B sales", MUST, 8, "");
    private static final Criterion CRM = new Criterion("CRM", NICE, 4, "");
    private static final List<Criterion> PROFILE = List.of(B2B, CRM);

    @Test
    void fullMarksForTrustedYesOnEverything() {
        ResumeScore score = ResumeScorer.score(PROFILE, List.of(fact("B2B sales", Match.YES), fact("CRM", Match.YES)));

        assertThat(score.score()).isEqualTo(100.0);
        assertThat(score.mustHavesMet()).isTrue();
        assertThat(score.missingMustHaves()).isEmpty();
    }

    @Test
    void criticalToHireIsCheckedInTheInterviewNotTheResume() {
        Criterion english = new Criterion("Fluent Hindi", Importance.CRITICAL, 7, "");
        ResumeScore score = ResumeScorer.score(List.of(B2B, english, CRM),
                List.of(fact("B2B sales", Match.YES), fact("CRM", Match.YES))); // never read for Hindi

        assertThat(score.score()).isEqualTo(100.0); // not in the total weight
        assertThat(score.mustHavesMet()).isTrue();  // and never "missing"
        assertThat(score.lines().get(1)).satisfies(line -> {
            assertThat(line.note()).isEqualTo("Checked in interview");
            assertThat(line.weight()).isZero();
            assertThat(line.isMissingMustHave()).isFalse();
        });
    }

    @Test
    void partialEarnsHalfTheWeight() {
        ResumeScore score = ResumeScorer.score(PROFILE, List.of(fact("B2B sales", Match.YES), fact("CRM", Match.PARTIAL)));

        assertThat(score.score()).isEqualTo(83.3); // (8 + 2) / 12
        assertThat(score.lines().get(1).points()).isEqualTo(2.0);
        assertThat(score.lines().get(1).note()).isEqualTo("Partial: half points");
    }

    @Test
    void unverifiedQuoteEarnsNothing() {
        ResumeScore score = ResumeScorer.score(PROFILE,
                List.of(fact("B2B sales", Match.YES), unverified("CRM", Match.YES)));

        assertThat(score.score()).isEqualTo(66.7); // 8 / 12
        assertThat(score.lines().get(1).note()).startsWith("Quote not found in resume");
    }

    @Test
    void mustHaveIsMetOnlyByATrustedYes() {
        assertThat(ResumeScorer.score(PROFILE, List.of(fact("B2B sales", Match.PARTIAL))).missingMustHaves())
                .containsExactly("B2B sales");
        assertThat(ResumeScorer.score(PROFILE, List.of(fact("B2B sales", Match.NO))).mustHavesMet()).isFalse();
        assertThat(ResumeScorer.score(PROFILE, List.of(unverified("B2B sales", Match.YES))).mustHavesMet()).isFalse();
        assertThat(ResumeScorer.score(PROFILE, List.of()).mustHavesMet()).isFalse(); // not read yet
    }

    @Test
    void missingNiceToHaveDoesNotBreakMustHaves() {
        ResumeScore score = ResumeScorer.score(PROFILE, List.of(fact("B2B sales", Match.YES), fact("CRM", Match.NO)));

        assertThat(score.mustHavesMet()).isTrue();
        assertThat(score.score()).isEqualTo(66.7);
        assertThat(score.lines().get(1).note()).isEqualTo("Not shown in resume");
    }

    @Test
    void criterionNeverReadScoresZeroAndSaysSo() {
        ResumeScore score = ResumeScorer.score(PROFILE, List.of(fact("B2B sales", Match.YES)));

        assertThat(score.lines().get(1).match()).isNull();
        assertThat(score.lines().get(1).note()).isEqualTo("Not read yet");
    }

    @Test
    void factsForRemovedCriteriaAreIgnored() {
        ResumeScore score = ResumeScorer.score(List.of(B2B),
                List.of(fact("B2B sales", Match.YES), fact("Old criterion", Match.YES)));

        assertThat(score.score()).isEqualTo(100.0);
        assertThat(score.lines()).hasSize(1);
    }

    private static ResumeFact fact(String criterion, Match match) {
        return new ResumeFact(criterion, match, "", match == Match.NO ? "" : "a quote", match != Match.NO, "v1", "m");
    }

    private static ResumeFact unverified(String criterion, Match match) {
        return new ResumeFact(criterion, match, "", "made-up quote", false, "v1", "m");
    }
}
