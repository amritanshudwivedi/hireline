package com.hireline.core.port;

import java.util.Optional;
import java.util.UUID;

import com.hireline.core.candidate.RejectionFeedbackDraft;

/** The AI's rejection feedback drafts, one per candidate. */
public interface RejectionFeedbackDrafts {

    /**
     * Starts a new draft (DRAFTING) with a new run id; the old text stays until the new one is saved, so "Draft again"
     * can send it to the AI as the version to differ from. Empty while one is being drafted: a double click starts one
     * call. A restart marks a draft still DRAFTING as FAILED (failInterrupted), so none is stuck.
     */
    Optional<UUID> startDrafting(long candidateId);

    Optional<RejectionFeedbackDraft> find(long candidateId);

    /** Saves only into the run it was asked for (a stage move or a newer press makes an older run's answer land nowhere). */
    void saveDraft(long candidateId, UUID run, String draft, String inputHash, String promptVersion, String model);

    void markFailed(long candidateId, UUID run, String error);

    /** At startup: a draft the restart cut off is FAILED, so the recruiter can press Draft again. */
    int failInterrupted();

    /** On every stage move: a draft is for the stage it was written in. */
    void delete(long candidateId);
}
