package com.hireline.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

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

    private static ResumeFact fact(String criterion, Match match, boolean verified) {
        return new ResumeFact(criterion, match, "v", match == Match.NO ? null : "a quote", verified, "v1", "fake");
    }
}
