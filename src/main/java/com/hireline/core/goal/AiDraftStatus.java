package com.hireline.core.goal;

/** Where the AI draft of a goal's role profile stands. */
public enum AiDraftStatus {
    /** The AI is writing its questions to the hiring manager (intake). */
    ASKING,
    /** The questions wait for the manager's answers. */
    QUESTIONS,
    DRAFTING,
    DONE,
    FAILED
}
