package com.hireline.core.port;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.goal.Intake;

public interface GoalRepository {

    /** Saves a new goal in DRAFTING state. */
    /** @param plannedRounds how many interview rounds the AI should draft */
    HiringGoal create(String rawText, int plannedRounds);

    Optional<HiringGoal> find(long id);

    /** Newest first. */
    List<HiringGoal> findAll();

    /**
     * The open jobs on this day: an approved profile, applications open, close date not passed
     * (same rule as the job page). Newest first.
     */
    List<HiringGoal> findOpen(LocalDate today);

    void setApplications(long id, boolean open, LocalDate closeOn, String changedBy);

    void markDraftDone(long id, String role, int targetHires, LocalDate deadline, List<String> assumptions);

    void markDraftFailed(long id, String error);

    /**
     * After "Discard draft": the goal's draft status back to DONE (a failed redraft of the discarded draft no longer
     * applies). Locks the goal row until the transaction ends; false while the AI is asking or drafting.
     */
    boolean settleDraftStatus(long id);

    /**
     * Moves the AI intake on and saves its questions and answers, only from {@code from}.
     *
     * @return false when the goal is no longer in {@code from} (someone else moved it on)
     */
    boolean moveIntake(long id, AiDraftStatus from, AiDraftStatus to, Intake intake);

    /**
     * An answer to the intake chat's latest question: QUESTIONS → {@code to}, only while the chat still has exactly
     * {@code questions} questions, so a late second answer never overwrites a newer chat.
     */
    boolean answerIntake(long id, int questions, AiDraftStatus to, Intake intake);

    /** FAILED → DRAFTING, clearing the error. False if the goal was not FAILED (e.g. a double click). */
    boolean restartFailedDraft(long id);

    /** Saves the recruiter's corrections and puts the goal back into DRAFTING for a redraft. */
    void startRedraft(long id, List<String> recruiterAssumptions);

    void updateDetails(long id, String role, int targetHires, LocalDate deadline);
}
