package com.hireline.app.goal;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;

/** Step 1 of phase 2: save the goal as typed, then let the AI draft a profile in the background. */
@Service
public class CreateGoal {

    /** Keeps the prompt (and its cost) bounded. */
    static final int MAX_LENGTH = 2000;

    private final GoalRepository goals;
    private final DraftRoleProfile drafter;

    public CreateGoal(GoalRepository goals, DraftRoleProfile drafter) {
        this.goals = goals;
        this.drafter = drafter;
    }

    public HiringGoal create(String rawText) {
        String text = rawText == null ? "" : rawText.strip();
        if (text.isEmpty()) {
            throw new InvalidInputException("Describe the hiring goal.");
        }
        if (text.length() > MAX_LENGTH) {
            throw new InvalidInputException("Keep the goal under " + MAX_LENGTH + " characters.");
        }
        HiringGoal goal = goals.create(text);
        drafter.draftInBackground(goal.id());
        return goal;
    }
}
