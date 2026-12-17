package com.hireline.core.profile;

import java.time.LocalDate;
import java.util.List;

/**
 * Goal details plus criteria, as the AI proposes them or the recruiter edits them.
 * Same shape for both, so the same rules check both.
 */
public record ProfileDraft(String role, Integer targetHires, LocalDate deadline, List<Criterion> criteria) {

    public ProfileDraft {
        role = role == null ? null : role.strip();
        criteria = criteria == null ? List.of() : List.copyOf(criteria);
    }
}
