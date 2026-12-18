package com.hireline.core.port;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.hireline.core.goal.HiringGoal;

public interface GoalRepository {

    /** Saves a new goal in DRAFTING state. */
    HiringGoal create(String rawText);

    Optional<HiringGoal> find(long id);

    /** Newest first. */
    List<HiringGoal> findAll();

    /** Goals with an approved profile: the open jobs (same rule as the job page). Newest first. */
    List<HiringGoal> findOpen();

    void markDraftDone(long id, String role, int targetHires, LocalDate deadline, List<String> assumptions);

    void markDraftFailed(long id, String error);

    /** Saves the recruiter's corrections and puts the goal back into DRAFTING for a redraft. */
    void startRedraft(long id, List<String> recruiterAssumptions);

    void updateDetails(long id, String role, int targetHires, LocalDate deadline);
}
