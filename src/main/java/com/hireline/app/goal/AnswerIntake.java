package com.hireline.app.goal;

import java.util.List;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.goal.Intake;
import com.hireline.core.port.GoalRepository;

/**
 * AI intake, step 2: the hiring manager answers the AI's questions (any left empty are skipped), or skips them
 * all; then the AI drafts the profile with the answers. The answers go to the AI as data, never as instructions.
 */
@Service
public class AnswerIntake {

    private final GoalRepository goals;
    private final DraftRoleProfile drafter;

    public AnswerIntake(GoalRepository goals, DraftRoleProfile drafter) {
        this.goals = goals;
        this.drafter = drafter;
    }

    /** @param answers one per question, in order; blank means skipped. Ignored when {@code skipAll}. */
    public void submit(long goalId, List<String> answers, boolean skipAll) {
        HiringGoal goal = goals.find(goalId).orElseThrow(() -> new InvalidInputException("No goal " + goalId));
        if (goal.aiDraftStatus() != AiDraftStatus.QUESTIONS || goal.intake() == null) {
            throw new InvalidInputException("The AI is not waiting for answers on this goal. Reload the page.");
        }
        Intake answered = goal.intake().withAnswers(skipAll || answers == null ? List.of() : answers);
        List<String> problems = answered.answerProblems();
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
        if (!goals.moveIntake(goalId, AiDraftStatus.QUESTIONS, AiDraftStatus.DRAFTING, answered)) {
            throw new InvalidInputException("These answers were already sent. Reload the page.");
        }
        drafter.draftInBackground(goalId);
    }
}
