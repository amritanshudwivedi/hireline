package com.hireline.core.port;

import java.util.Optional;

import com.hireline.core.candidate.RejectionFeedbackDraft;

/** The AI's rejection feedback drafts, one per candidate. */
public interface RejectionFeedbackDrafts {

    /**
     * Starts a new draft (DRAFTING); the old text stays until the new one is saved, so "Draft again" can send it to the
     * AI as the version to differ from. False when one is being drafted now (started in the
     * last 2 minutes): a double click starts one call. An older DRAFTING row (a restart) is replaced.
     */
    boolean startDrafting(long candidateId);

    Optional<RejectionFeedbackDraft> find(long candidateId);

    void saveDraft(long candidateId, String draft, String promptVersion, String model);

    void markFailed(long candidateId, String error);

    /** On every stage move: a draft is for the stage it was written in. */
    void delete(long candidateId);
}
