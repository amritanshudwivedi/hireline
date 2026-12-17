package com.hireline.app.goal;

import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.ProfileDraft;

/**
 * Background job: the AI reads the goal text and proposes role, target, deadline and criteria,
 * plus the assumptions it made to fill gaps in the text.
 * The result is only a draft (version 1); nothing is used until a recruiter approves it.
 */
@Service
public class DraftRoleProfile {

    static final String PROMPT_NAME = "draft-role-profile";
    static final String PROMPT_VERSION = "v2";

    private static final Logger log = LoggerFactory.getLogger(DraftRoleProfile.class);

    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final TransactionTemplate tx;

    public DraftRoleProfile(GoalRepository goals, RoleProfileRepository profiles, PromptLibrary prompts,
                            StructuredLlmCall llm, TransactionTemplate tx) {
        this.goals = goals;
        this.profiles = profiles;
        this.prompts = prompts;
        this.llm = llm;
        this.tx = tx;
    }

    /** Returns at once; the goal moves to DONE or FAILED when done (design rule 5). */
    @Async
    public void draftInBackground(long goalId) {
        draft(goalId);
    }

    void draft(long goalId) {
        try {
            HiringGoal goal = goals.find(goalId).orElseThrow();
            Prompt prompt = prompts.load(PROMPT_NAME, PROMPT_VERSION);
            // Today's date lets the model resolve "by March" to a real date.
            String input = "Today's date: " + LocalDate.now() + "\n\nHiring goal:\n" + goal.rawText();
            var result = llm.call(new LlmRequest(prompt.name(), prompt.version(), prompt.text(), input),
                    new ProfileDraftReader());

            ProfileDraft draft = result.value().profile();
            tx.executeWithoutResult(status -> {
                profiles.insert(goalId, 1, draft.criteria(), result.promptVersion(), result.model());
                goals.markDraftDone(goalId, draft.role(), draft.targetHires(), draft.deadline(),
                        result.value().assumptions());
            });
        } catch (LlmCallFailedException e) {
            goals.markDraftFailed(goalId, e.getMessage());
        } catch (RuntimeException e) {
            // Never leave a goal stuck in DRAFTING.
            log.error("Drafting role profile for goal {} failed", goalId, e);
            goals.markDraftFailed(goalId, "Unexpected error: " + e.getMessage());
        }
    }
}
