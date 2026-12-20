package com.hireline.core.pipeline;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.ResumeFact;

/**
 * Who a change of criteria moves across the bar (all must-haves met and score at least the bar, as "lower the bar"
 * counts it), worked out from saved resume facts with no AI (design rule 2). Used to preview a draft against the
 * live version before the recruiter approves it.
 * <p>
 * A criterion the draft adds was never read from anyone's resume yet (the AI reads it after approval), so the preview
 * leaves it out rather than count everyone as missing it; {@link Result#notPreviewed()} names those.
 */
public final class BarChange {

    private BarChange() {
    }

    /**
     * @param relaxed      must-haves in the live version that are not must-haves in the draft (nice-to-have or gone)
     * @param tightened    criteria that are must-haves in the draft but not in the live version
     * @param gained       people who meet the bar with the draft and not with the live version
     * @param lost         people who meet it with the live version and not with the draft
     * @param notPreviewed new criteria in the draft, left out of the preview until their facts are read
     */
    public record Result(List<String> relaxed, List<String> tightened, List<Long> gained, List<Long> lost,
                         List<String> notPreviewed) {
        public boolean changesAnything() {
            return !gained.isEmpty() || !lost.isEmpty();
        }
    }

    /** @param facts each person's saved facts, in the order they should be listed (e.g. ranked) */
    public static Result compare(List<Criterion> live, List<Criterion> draft, Map<Long, List<ResumeFact>> facts,
                                 double barScore) {
        Set<String> liveNames = names(live, null);
        List<Criterion> previewed = draft.stream().filter(c -> liveNames.contains(key(c.name()))).toList();
        List<String> notPreviewed = draft.stream().filter(c -> !liveNames.contains(key(c.name())))
                .map(Criterion::name).toList();
        Set<String> liveMust = names(live, Importance.MUST);
        Set<String> draftMust = names(draft, Importance.MUST);
        List<String> relaxed = live.stream().filter(c -> c.importance() == Importance.MUST && !draftMust.contains(key(c.name())))
                .map(Criterion::name).toList();
        List<String> tightened = draft.stream().filter(c -> c.importance() == Importance.MUST && !liveMust.contains(key(c.name())))
                .map(Criterion::name).toList();
        List<Long> gained = new ArrayList<>();
        List<Long> lost = new ArrayList<>();
        facts.forEach((id, theirs) -> {
            boolean before = MustHaveRelaxation.meetsBar(live, theirs, barScore);
            boolean after = !previewed.isEmpty() && MustHaveRelaxation.meetsBar(previewed, theirs, barScore);
            if (after && !before) {
                gained.add(id);
            } else if (before && !after) {
                lost.add(id);
            }
        });
        return new Result(relaxed, tightened, List.copyOf(gained), List.copyOf(lost), notPreviewed);
    }

    private static Set<String> names(List<Criterion> criteria, Importance only) {
        return criteria.stream().filter(c -> only == null || c.importance() == only).map(c -> key(c.name()))
                .collect(Collectors.toSet());
    }

    /** The exact name, as ResumeScorer looks a fact up: a draft that only changes a name's case is a new criterion. */
    private static String key(String name) {
        return name;
    }
}
