package com.hireline.app.goal;

import java.time.LocalDate;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;

/** The recruiter opens, closes or reopens a job's applications. Who and when are recorded. */
@Service
public class ManageApplications {

    private final GoalRepository goals;

    public ManageApplications(GoalRepository goals) {
        this.goals = goals;
    }

    /** Opens (or reopens) applications until closeOn, or with no end date when closeOn is null. */
    public void open(long goalId, LocalDate closeOn, String changedBy) {
        String name = requireName(changedBy);
        if (closeOn != null && closeOn.isBefore(LocalDate.now())) {
            throw new InvalidInputException("Pick today or a later date, or leave it empty for no end date.");
        }
        requireGoal(goalId);
        goals.setApplications(goalId, true, closeOn, name);
    }

    /** Closes applications now. The close date is kept, so the page can show what it was. */
    public void close(long goalId, String changedBy) {
        String name = requireName(changedBy);
        HiringGoal goal = requireGoal(goalId);
        goals.setApplications(goalId, false, goal.applications().closeOn(), name);
    }

    private HiringGoal requireGoal(long goalId) {
        return goals.find(goalId).orElseThrow(() -> new InvalidInputException("No goal " + goalId));
    }

    private static String requireName(String changedBy) {
        if (changedBy == null || changedBy.isBlank()) {
            throw new InvalidInputException("Enter your name.");
        }
        return changedBy.strip();
    }
}
