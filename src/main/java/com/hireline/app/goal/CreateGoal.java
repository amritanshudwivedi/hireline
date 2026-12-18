package com.hireline.app.goal;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.profile.RoundPlan;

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
        return create(rawText, RoundPlan.DEFAULT_ROUNDS);
    }

    /** @param plannedRounds interview rounds the AI should draft, 3 to 7; the recruiter can change the plan later */
    public HiringGoal create(String rawText, int plannedRounds) {
        if (plannedRounds < RoundPlan.MIN_ROUNDS || plannedRounds > RoundPlan.MAX_ROUNDS) {
            throw new InvalidInputException("Choose " + RoundPlan.MIN_ROUNDS + " to " + RoundPlan.MAX_ROUNDS
                    + " interview rounds.");
        }
        String text = rawText == null ? "" : rawText.strip();
        if (text.isEmpty()) {
            throw new InvalidInputException("Describe the hiring goal.");
        }
        if (text.length() > MAX_LENGTH) {
            throw new InvalidInputException("Keep the goal under " + MAX_LENGTH + " characters.");
        }
        HiringGoal goal = goals.create(text, plannedRounds);
        drafter.draftInBackground(goal.id());
        return goal;
    }
}
