package com.hireline.app.goal;

import java.util.List;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.goal.Intake;
import com.hireline.core.port.GoalRepository;

/**
 * The intake chat, the manager's side: answer the AI's latest question, skip it, or stop the chat ("Enough,
 * draft now"). The answer goes to the AI as data, never as instructions. After an answer or a skip the AI asks
 * its next question in the background, unless code's cap is reached; then, or on "enough", the AI drafts.
 */
@Service
public class AnswerIntake {

    public enum Action { ANSWER, SKIP, ENOUGH }

    private final GoalRepository goals;
    private final AskIntakeQuestions ask;
    private final DraftRoleProfile drafter;

    public AnswerIntake(GoalRepository goals, AskIntakeQuestions ask, DraftRoleProfile drafter) {
        this.goals = goals;
        this.ask = ask;
        this.drafter = drafter;
    }

    /**
     * @param question which question this answers (1, 2, …): a second press of Send must not answer the next one
     * @param answer   to that question; ignored on SKIP; on ENOUGH, kept if not blank
     */
    public void submit(long goalId, int question, String answer, Action action) {
        HiringGoal goal = goals.find(goalId).orElseThrow(() -> new InvalidInputException("No goal " + goalId));
        if (goal.aiDraftStatus() != AiDraftStatus.QUESTIONS || goal.intake() == null
                || goal.intake().questions().size() != question) {
            throw new InvalidInputException("This answer was already sent. Reload the page.");
        }
        if (action == Action.ANSWER && (answer == null || answer.isBlank())) {
            throw new InvalidInputException("Write an answer, or press \"Skip this question\".");
        }
        Intake chat = goal.intake().answerLast(action == Action.SKIP ? null : answer);
        List<String> problems = chat.answerProblems();
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
        boolean draftNow = action == Action.ENOUGH || chat.full();
        AiDraftStatus next = draftNow ? AiDraftStatus.DRAFTING : AiDraftStatus.ASKING;
        if (!goals.moveIntake(goalId, AiDraftStatus.QUESTIONS, next, chat)) {
            throw new InvalidInputException("This answer was already sent. Reload the page.");
        }
        if (draftNow) {
            drafter.draftInBackground(goalId);
        } else {
            ask.askInBackground(goalId);
        }
    }
}
