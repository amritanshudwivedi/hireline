package com.hireline.core.goal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A business hiring goal, entered in plain words.
 * role, targetHires and deadline are null until the AI draft is DONE.
 *
 * @param aiDraftAssumptions    gaps the AI filled in its latest draft, shown to the recruiter
 * @param recruiterAssumptions the recruiter's corrections, sent to the AI on a redraft; empty if none
 * @param applications         whether the job page takes applications
 * @param intake               the AI's questions and the manager's answers; null when the AI asked none
 */
public record HiringGoal(
        long id,
        String rawText,
        String role,
        Integer targetHires,
        LocalDate deadline,
        AiDraftStatus aiDraftStatus,
        String aiDraftError,
        List<String> aiDraftAssumptions,
        List<String> recruiterAssumptions,
        Applications applications,
        int plannedRounds,
        Instant createdAt,
        Intake intake) {

    public HiringGoal {
        aiDraftAssumptions = aiDraftAssumptions == null ? List.of() : List.copyOf(aiDraftAssumptions);
        recruiterAssumptions = recruiterAssumptions == null ? List.of() : List.copyOf(recruiterAssumptions);
    }
}
