package com.hireline.core.scoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

/**
 * The resume decision rule, in code (design rule 1: AI reads, code decides).
 * <ul>
 *   <li>YES earns the criterion's full weight, PARTIAL half, NO nothing.</li>
 *   <li>A YES or PARTIAL whose quote was not found in the resume earns nothing.</li>
 *   <li>Score = points earned ÷ total weight × 100.</li>
 *   <li>A must-have counts as met only with a trusted YES. Missing any must-have puts the
 *       candidate below everyone who has them all (see the ranking query).</li>
 *   <li>A critical-to-hire criterion is not a resume check: it is shown as "checked in interview" and
 *       counts in neither the score nor the must-haves.</li>
 * </ul>
 */
public final class ResumeScorer {

    public static final String CHECKED_IN_INTERVIEW = "Checked in interview";

    private ResumeScorer() {
    }

    public static ResumeScore score(List<Criterion> criteria, List<ResumeFact> facts) {
        Map<String, ResumeFact> byCriterion = new LinkedHashMap<>();
        facts.forEach(fact -> byCriterion.putIfAbsent(fact.criterion(), fact));

        List<ResumeScore.Line> lines = new ArrayList<>();
        double earned = 0;
        int totalWeight = 0;
        for (Criterion criterion : criteria) {
            if (!criterion.importance().isResumeCheck()) {
                // Weight 0: it is not part of the score, so the page's totals add up.
                lines.add(new ResumeScore.Line(criterion.name(), criterion.importance(), 0, null, 0,
                        CHECKED_IN_INTERVIEW));
                continue;
            }
            ResumeScore.Line line = line(criterion, byCriterion.get(criterion.name()));
            lines.add(line);
            earned += line.points();
            totalWeight += criterion.weight();
        }
        double score = totalWeight == 0 ? 0 : Math.round(earned / totalWeight * 1000) / 10.0;
        boolean mustHavesMet = lines.stream().noneMatch(ResumeScore.Line::isMissingMustHave);
        return new ResumeScore(score, mustHavesMet, lines);
    }

    private static ResumeScore.Line line(Criterion criterion, ResumeFact fact) {
        if (fact == null) {
            return new ResumeScore.Line(criterion.name(), criterion.importance(), criterion.weight(), null, 0,
                    "Not read yet");
        }
        if (!fact.isTrusted()) {
            return new ResumeScore.Line(criterion.name(), criterion.importance(), criterion.weight(), fact.match(), 0,
                    "Quote not found in resume, so not counted");
        }
        double share = switch (fact.match()) {
            case YES -> 1.0;
            case PARTIAL -> 0.5;
            case NO -> 0.0;
        };
        String note = switch (fact.match()) {
            case YES -> "";
            case PARTIAL -> criterion.importance() == Importance.MUST
                    ? "Partial: half points, and the must-have is not met"
                    : "Partial: half points";
            case NO -> "Not shown in resume";
        };
        return new ResumeScore.Line(criterion.name(), criterion.importance(), criterion.weight(), fact.match(),
                criterion.weight() * share, note);
    }
}
