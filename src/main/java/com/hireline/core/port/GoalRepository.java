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

    void markDraftDone(long id, String role, int targetHires, LocalDate deadline, List<String> assumptions);

    void markDraftFailed(long id, String error);

    void updateDetails(long id, String role, int targetHires, LocalDate deadline);
}
