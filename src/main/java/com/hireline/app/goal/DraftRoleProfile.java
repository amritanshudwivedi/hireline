package com.hireline.app.goal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.llm.LlmCallFailedException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.Prompt;
import com.hireline.core.port.PromptLibrary;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.profile.RoleProfile;

/**
 * Background job: the AI reads the goal text and proposes role, target, deadline, criteria, the round plan
 * and the AI interview spec, plus the assumptions it made to fill gaps in the text.
 * The first run creates draft version 1. A redraft (with the recruiter's corrections) replaces
 * the current draft's criteria. Nothing is used until a recruiter approves it.
 */
@Service
public class DraftRoleProfile {

    static final String PROMPT_NAME = "draft-role-profile";
    static final String PROMPT_VERSION = "v6";

    private static final Logger log = LoggerFactory.getLogger(DraftRoleProfile.class);

    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final PromptLibrary prompts;
    private final StructuredLlmCall llm;
    private final TransactionTemplate tx;
    private final RoundPlans roundPlans;

    public DraftRoleProfile(GoalRepository goals, RoleProfileRepository profiles, PromptLibrary prompts,
                            StructuredLlmCall llm, TransactionTemplate tx, RoundPlans roundPlans) {
        this.roundPlans = roundPlans;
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
            String input = input(LocalDate.now(), goal.rawText(), goal.plannedRounds(), goal.recruiterAssumptions());
            var result = llm.call(new LlmRequest(prompt.name(), prompt.version(), prompt.text(), input),
                    new ProfileDraftReader(goal.plannedRounds()));

            ProfileDraft draft = result.value().profile();
            InterviewSpec spec = draft.interviewSpec();
            RoundPlan plan = roundPlans.prepare(draft.roundPlan(), spec);
            Optional<RoleProfile> current = profiles.findLatest(goalId);
            if (current.isPresent() && current.get().isApproved()) {
                throw new IllegalStateException("Version " + current.get().version() + " is approved; refusing to redraft it");
            }
            tx.executeWithoutResult(status -> {
                if (current.isPresent()) {
                    profiles.replaceDraft(current.get().id(), draft.criteria(), plan, spec, result.promptVersion(), result.model());
                } else {
                    profiles.insert(goalId, 1, draft.criteria(), plan, spec, result.promptVersion(), result.model());
                }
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

    /** Today's date lets the model resolve "by March" to a real date. Corrections go last, so they win. */
    static String input(LocalDate today, String goalText, int plannedRounds, List<String> corrections) {
        StringBuilder text = new StringBuilder("Today's date: ").append(today)
                .append("\n\nHiring goal:\n").append(goalText)
                .append("\n\nInterview rounds wanted: ").append(plannedRounds);
        if (!corrections.isEmpty()) {
            text.append("\n\nRecruiter corrections (these override anything you would assume):\n");
            corrections.forEach(line -> text.append("- ").append(line).append('\n'));
        }
        return text.toString();
    }
}
