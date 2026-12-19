package com.hireline.app.goal;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.AiDraftStatus;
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
    private final AskIntakeQuestions intake;

    public CreateGoal(GoalRepository goals, DraftRoleProfile drafter, AskIntakeQuestions intake) {
        this.goals = goals;
        this.drafter = drafter;
        this.intake = intake;
    }

    public HiringGoal create(String rawText) {
        return create(rawText, RoundPlan.DEFAULT_ROUNDS);
    }

    /** @param plannedRounds interview rounds the AI should draft, 3 to 7; the recruiter can change the plan later */
    public HiringGoal create(String rawText, int plannedRounds) {
        return create(rawText, plannedRounds, false);
    }

    /**
     * @param askFirst the AI asks the hiring manager up to 5 questions before it drafts (AI intake); otherwise
     *                 it drafts from the goal alone at once
     */
    public HiringGoal create(String rawText, int plannedRounds, boolean askFirst) {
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
        if (askFirst && goals.moveIntake(goal.id(), AiDraftStatus.DRAFTING, AiDraftStatus.ASKING, null)) {
            intake.askInBackground(goal.id());
            return goals.find(goal.id()).orElseThrow();
        }
        drafter.draftInBackground(goal.id());
        return goal;
    }
}
