package com.hireline.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

/** Who a draft moves across the bar, from saved facts (the goal page's "What this draft changes"). */
class BarChangeTest {

    static final List<Criterion> LIVE = List.of(
            new Criterion("B2B sales", Importance.MUST, 5, "r"),
            new Criterion("Cold calling", Importance.MUST, 5, "r"));
    static final List<Criterion> RELAXED = List.of(
            new Criterion("B2B sales", Importance.MUST, 5, "r"),
            new Criterion("Cold calling", Importance.NICE, 5, "r"));

    @Test
    void relaxingAMustHaveNamesWhoNowMeetsTheBar() {
        Map<Long, List<ResumeFact>> facts = new LinkedHashMap<>();
        facts.put(1L, List.of(yes("B2B sales"), yes("Cold calling")));   // meets both: no change
        facts.put(2L, List.of(yes("B2B sales"), no("Cold calling")));    // only B2B: 50 of 100 points, at the bar of 50 once cold calling is a nice-to-have
        facts.put(3L, List.of(no("B2B sales"), yes("Cold calling")));    // misses the remaining must-have

        BarChange.Result result = BarChange.compare(LIVE, RELAXED, facts, 50);

        assertThat(result.relaxed()).containsExactly("Cold calling");
        assertThat(result.tightened()).isEmpty();
        assertThat(result.gained()).containsExactly(2L);
        assertThat(result.lost()).isEmpty();
    }

    @Test
    void tighteningNamesWhoWouldNoLongerMeetItAndANewCriterionIsLeftOut() {
        List<Criterion> draft = List.of(
                new Criterion("B2B sales", Importance.MUST, 5, "r"),
                new Criterion("Cold calling", Importance.MUST, 5, "r"),
                new Criterion("Hindi", Importance.MUST, 5, "r"));
        Map<Long, List<ResumeFact>> facts = Map.of(1L, List.of(yes("B2B sales"), yes("Cold calling")));

        BarChange.Result result = BarChange.compare(RELAXED, draft, facts, 50);

        assertThat(result.tightened()).containsExactly("Cold calling", "Hindi");
        assertThat(result.notPreviewed()).containsExactly("Hindi"); // never read yet: not counted as missing
        assertThat(result.lost()).isEmpty();
        assertThat(result.changesAnything()).isFalse();
    }

    /** Code review: the scorer looks facts up by the exact name, so a name whose case changed is new, not previewed. */
    @Test
    void aNameThatOnlyChangedCaseIsNewNotMissedByEveryone() {
        List<Criterion> draft = List.of(
                new Criterion("B2B Sales", Importance.MUST, 5, "r"),
                new Criterion("Cold calling", Importance.MUST, 5, "r"));
        Map<Long, List<ResumeFact>> facts = Map.of(1L, List.of(yes("B2B sales"), yes("Cold calling")));

        BarChange.Result result = BarChange.compare(LIVE, draft, facts, 50);

        assertThat(result.notPreviewed()).containsExactly("B2B Sales");
        assertThat(result.lost()).isEmpty();
    }

    static ResumeFact yes(String criterion) {
        return new ResumeFact(criterion, Match.YES, "v", "a quote", true, "v1", "fake");
    }

    static ResumeFact no(String criterion) {
        return new ResumeFact(criterion, Match.NO, null, null, false, "v1", "fake");
    }
}
