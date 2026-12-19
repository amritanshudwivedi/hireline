package com.hireline.app.goal;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.GoalRepository;

/**
 * A restart while the AI was writing its questions leaves the goal in ASKING: ask again, in the background.
 * A separate bean, so the call goes through the proxy and {@code @Async} applies (design rule 5).
 */
@Component
class ResumeIntake {

    private final GoalRepository goals;
    private final AskIntakeQuestions intake;

    ResumeIntake(GoalRepository goals, AskIntakeQuestions intake) {
        this.goals = goals;
        this.intake = intake;
    }

    @EventListener(ApplicationReadyEvent.class)
    void afterRestart() {
        goals.findAll().stream().filter(goal -> goal.aiDraftStatus() == AiDraftStatus.ASKING)
                .forEach(goal -> intake.askInBackground(goal.id()));
    }
}
