package com.hireline.core.profile;

import java.time.LocalDate;
import java.util.List;

import com.hireline.core.interview.InterviewSpec;

/**
 * Goal details plus criteria, round plan and interview spec, as the AI proposes them or the recruiter edits them.
 * Same shape for both, so the same rules check both.
 *
 * @param interviewSpec null when an edit leaves the spec as it is (the draft's own spec is kept)
 */
public record ProfileDraft(String role, Integer targetHires, LocalDate deadline, List<Criterion> criteria,
                           RoundPlan roundPlan, InterviewSpec interviewSpec) {

    public ProfileDraft {
        role = role == null ? null : role.strip();
        criteria = criteria == null ? List.of() : List.copyOf(criteria);
    }

    /** An edit that leaves the interview spec as it is. */
    public ProfileDraft(String role, Integer targetHires, LocalDate deadline, List<Criterion> criteria,
                        RoundPlan roundPlan) {
        this(role, targetHires, deadline, criteria, roundPlan, null);
    }

    public ProfileDraft withInterviewSpec(InterviewSpec spec) {
        return new ProfileDraft(role, targetHires, deadline, criteria, roundPlan, spec);
    }
}
