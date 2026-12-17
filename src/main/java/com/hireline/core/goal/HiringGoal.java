package com.hireline.core.goal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A business hiring goal, entered in plain words.
 * role, targetHires and deadline are null until the AI draft is DONE.
 *
 * @param aiDraftAssumptions gaps the AI filled when reading rawText, shown to the recruiter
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
        Instant createdAt) {

    public HiringGoal {
        aiDraftAssumptions = aiDraftAssumptions == null ? List.of() : List.copyOf(aiDraftAssumptions);
    }
}
