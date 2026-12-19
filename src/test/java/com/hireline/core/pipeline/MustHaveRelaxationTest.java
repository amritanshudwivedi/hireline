package com.hireline.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.interview.Skill;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

class MustHaveRelaxationTest {

    static final Criterion A = new Criterion("A", Importance.MUST, 5, "");
    static final Criterion B = new Criterion("B", Importance.MUST, 5, "");
    static final List<Criterion> CRITERIA = List.of(A, B);

    @Test
    void countsOnlyPeopleTheChangeLiftsOverTheBar() {
        List<List<ResumeFact>> pool = List.of(
                List.of(fact("A", Match.YES, true), fact("B", Match.NO, true)),      // 50: too low either way
                List.of(fact("A", Match.YES, true), fact("B", Match.PARTIAL, true)), // 75, B not met: relaxing B helps
                List.of(fact("A", Match.YES, false), fact("B", Match.YES, true)),    // unverified A earns nothing: 50
                List.of(fact("A", Match.YES, true), fact("B", Match.YES, true)));    // already meets the bar

        List<MustHaveRelaxation.Option> options = MustHaveRelaxation.options(CRITERIA, null, pool, 70);

        assertThat(options).singleElement().satisfies(option -> {
            assertThat(option.criterion()).isEqualTo("B");
            assertThat(option.who()).containsExactly(1);
        });
    }

    @Test
    void neverSuggestsRemovingTheLastMustHave() {
        List<Criterion> oneMust = List.of(A, new Criterion("B", Importance.NICE, 5, ""));
        List<List<ResumeFact>> pool = List.of(List.of(fact("A", Match.PARTIAL, true), fact("B", Match.YES, true)));
        assertThat(MustHaveRelaxation.options(oneMust, null, pool, 70)).isEmpty();
    }

    /** Critical-to-hire is not a resume check, so relaxing it would add nobody: never offered. */
    @Test
    void neverOffersCriticalToHire() {
        List<Criterion> criteria = List.of(A, B, new Criterion("Fluent Hindi", Importance.CRITICAL, 5, ""));
        List<List<ResumeFact>> pool = List.of(List.of(fact("A", Match.YES, true), fact("B", Match.PARTIAL, true)));
        assertThat(MustHaveRelaxation.options(criteria, null, pool, 70))
                .extracting(MustHaveRelaxation.Option::criterion).containsExactly("B");
        assertThat(MustHaveRelaxation.relax(criteria, null, "Fluent Hindi")).isEmpty();
    }

    @Test
    void neverLeavesTheInterviewWithoutAMustHaveSkill() {
        Skill fromB = new Skill("Closing", Importance.MUST, "d", InterviewStage.CLOSE, "B");
        Skill fromA = new Skill("Discovery", Importance.NICE, "d", InterviewStage.EXPLORE, "A");
        InterviewSpec spec = new InterviewSpec(null, "t", "Priya", "buyer", "s", "b", "o", List.of(fromA, fromB),
                Map.of(), Map.of());
        assertThat(MustHaveRelaxation.relax(CRITERIA, spec, "B")).isEmpty(); // Closing was the only MUST skill
        assertThat(MustHaveRelaxation.relax(CRITERIA, spec, "A")).isPresent();
    }

    private static ResumeFact fact(String criterion, Match match, boolean verified) {
        return new ResumeFact(criterion, match, "v", match == Match.NO ? null : "a quote", verified, "v1", "fake");
    }
}
