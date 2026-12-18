package com.hireline.app.goal;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.port.GoalRepository;

/**
 * The recruiter tries a failed AI draft again (e.g. the provider was unreachable). The same background
 * job runs: a first draft, or a redraft with the saved corrections. No automatic retries beyond the one
 * in StructuredLlmCall: AI calls cost money, so a person decides.
 */
@Service
public class RetryDraft {

    private final GoalRepository goals;
    private final DraftRoleProfile drafter;

    public RetryDraft(GoalRepository goals, DraftRoleProfile drafter) {
        this.goals = goals;
        this.drafter = drafter;
    }

    public void retry(long goalId) {
        if (!goals.restartFailedDraft(goalId)) {
            throw new InvalidInputException("Only a failed draft can be tried again.");
        }
        drafter.draftInBackground(goalId);
    }
}
