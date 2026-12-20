package com.hireline.core.port;

import java.util.Optional;

import com.hireline.core.candidate.RejectionFeedbackDraft;

/** The AI's rejection feedback drafts, one per candidate. */
public interface RejectionFeedbackDrafts {

    /**
     * Starts a new draft (DRAFTING), replacing the old one. False when one is being drafted now (started in the
     * last 2 minutes): a double click starts one call. An older DRAFTING row (a restart) is replaced.
     */
    boolean startDrafting(long candidateId);

    Optional<RejectionFeedbackDraft> find(long candidateId);

    void saveDraft(long candidateId, String draft, String promptVersion, String model);

    void markFailed(long candidateId, String error);
}
