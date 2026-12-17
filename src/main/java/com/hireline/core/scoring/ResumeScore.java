package com.hireline.core.scoring;

import java.util.List;

import com.hireline.core.profile.Importance;
import com.hireline.core.resume.Match;

/**
 * A candidate's score against one profile version, with the reason for every point.
 *
 * @param score        points earned ÷ total weight × 100, one decimal
 * @param mustHavesMet false puts the candidate below everyone who has all must-haves
 */
public record ResumeScore(double score, boolean mustHavesMet, List<Line> lines) {

    public ResumeScore {
        lines = List.copyOf(lines);
    }

    /**
     * One criterion's contribution.
     *
     * @param match null if the resume has not been read for this criterion
     * @param note  why the points are what they are, for the recruiter
     */
    public record Line(String criterion, Importance importance, int weight, Match match, double points, String note) {

        /** Only a trusted YES earns the full weight, so a must-have with anything less is missing. */
        public boolean isMissingMustHave() {
            return importance == Importance.MUST && points < weight;
        }
    }

    public List<String> missingMustHaves() {
        return lines.stream().filter(Line::isMissingMustHave).map(Line::criterion).toList();
    }
}
