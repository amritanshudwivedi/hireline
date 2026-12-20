package com.hireline.app.goal;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.ScreenCandidate;
import com.hireline.app.interview.InterviewSpecs;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.pipeline.MustHaveRelaxation;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.ProfileRules;
import com.hireline.core.profile.RoleProfile;

/**
 * The recruiter's side (design rule 3): edit the draft, approve it, or open a new version.
 * Approved versions are never changed, so any score can be traced to the exact criteria behind it.
 */
@Service
public class ReviewRoleProfile {

    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final CandidateRepository candidates;
    private final ScreenCandidate screener;
    private final TransactionTemplate tx;
    private final RoundPlans roundPlans;
    private final InterviewSpecs specs;

    public ReviewRoleProfile(GoalRepository goals, RoleProfileRepository profiles, CandidateRepository candidates,
                             ScreenCandidate screener, TransactionTemplate tx, RoundPlans roundPlans,
                             InterviewSpecs specs) {
        this.roundPlans = roundPlans;
        this.specs = specs;
        this.goals = goals;
        this.profiles = profiles;
        this.candidates = candidates;
        this.screener = screener;
        this.tx = tx;
    }

    /**
     * Saves the recruiter's edit to the draft. The interview spec's text can be edited; its skills cannot
     * (they change only by a redraft), so they are always taken from the draft as saved.
     */
    public void saveDraft(long goalId, ProfileDraft edited) {
        saveDraft(goalId, edited, null);
    }

    /**
     * Also saves the job description the manager edited, checked with the rest: nothing is saved unless all of
     * it passes. Null leaves the draft's job description as it is.
     */
    public void saveDraft(long goalId, ProfileDraft edited, JobDescription jobDescription) {
        RoleProfile draft = currentDraft(goalId);
        InterviewSpec spec = spec(draft, edited.interviewSpec());
        ProfileDraft checked = edited.withInterviewSpec(spec);
        List<String> problems = new java.util.ArrayList<>(ProfileRules.check(checked));
        problems.addAll(ProfileRules.protectedTraitsIn(checked.roundPlan(), checked.interviewSpec()));
        if (jobDescription != null) {
            problems.addAll(jobDescription.problems());
        }
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
        tx.executeWithoutResult(status -> {
            goals.updateDetails(goalId, edited.role(), edited.targetHires(), edited.deadline());
            profiles.updateDraft(draft.id(), edited.criteria(), roundPlans.prepare(edited.roundPlan(), spec), spec);
            if (jobDescription != null) {
                profiles.updateJobDescription(draft.id(), jobDescription);
            }
        });
    }

    /** The draft's spec with the edited text, or unchanged when the edit has no spec. */
    private static InterviewSpec spec(RoleProfile draft, InterviewSpec edited) {
        InterviewSpec saved = draft.interviewSpec();
        if (edited == null || saved == null) {
            return saved;
        }
        return saved.withText(edited.title(), edited.personaName(), edited.personaRole(), edited.scenario(),
                edited.candidateBrief(), edited.opening(), edited.stageGoals(), edited.fallbacks());
    }

    public void approve(long goalId, String approvedBy) {
        if (approvedBy == null || approvedBy.isBlank()) {
            throw new InvalidInputException("Enter your name to approve.");
        }
        RoleProfile draft = currentDraft(goalId);
        // A draft saved before the CV rule (prompt v6, spoken English as a must-have) cannot go live unchanged.
        // Only that rule and protected traits: other checks ran when the draft was saved, and older drafts (e.g. with
        // no round plan) were approvable before and stay so.
        List<String> problems = new java.util.ArrayList<>(ProfileRules.mustHavesACvCanShow(draft.criteria()));
        problems.addAll(ProfileRules.protectedTraits(draft.criteria())); // a draft saved before this rule, too
        problems.addAll(ProfileRules.protectedTraitsIn(draft.roundPlan(), draft.interviewSpec()));
        if (draft.jobDescription() != null) { // and its job description, which goes on the public job page
            problems.addAll(draft.jobDescription().protectedTraitProblems());
        }
        if (!problems.isEmpty()) {
            throw new InvalidInputException(problems);
        }
        if (!profiles.approve(draft.id(), approvedBy.strip(), draft.criteria())) {
            throw new InvalidInputException("The draft changed while you were approving it. Reload the page and check it again.");
        }
        // The bar changed: re-score everyone against it. Only criteria never read before need the AI.
        candidates.findByGoal(goalId).forEach(candidate -> screener.screenInBackground(candidate.id()));
    }

    /** Copies the approved version into a new draft. If a draft already exists, returns it. */
    public RoleProfile startNewVersion(long goalId) {
        RoleProfile latest = latest(goalId);
        if (!latest.isApproved()) {
            return latest;
        }
        // A version without its own plan or spec (approved before them) starts the new one from the defaults.
        RoleProfile next = profiles.insert(goalId, latest.version() + 1, latest.criteria(), roundPlans.inUse(latest).plan(),
                specs.forProfile(latest).withVersion(null), latest.promptVersion(), latest.model());
        if (latest.jobDescription() != null || latest.intake() != null) {
            profiles.updateJobDescription(next.id(), latest.jobDescription());
            profiles.setIntake(next.id(), latest.intake());
            return profiles.find(goalId, next.version()).orElseThrow();
        }
        return next;
    }


    /**
     * Drops the open draft over an approved version; the approved one stays live. Not for a goal's first version
     * (there is nothing to go back to) and not while the AI redrafts: the goal row is locked first, so a redraft
     * cannot start in between. A failed redraft of the dropped draft no longer applies, so the goal's status goes
     * back to DONE. Known limit: the role, target hires and deadline live on the goal and keep any edit saved in
     * the draft.
     */
    public void discardDraft(long goalId) {
        RoleProfile draft = currentDraft(goalId);
        if (profiles.findLatestApproved(goalId).isEmpty()) {
            throw new InvalidInputException("This is the first version, so there is no approved version to go back to.");
        }
        tx.executeWithoutResult(status -> {
            if (!goals.settleDraftStatus(goalId)) {
                throw new InvalidInputException("The AI is drafting this profile. Wait for it, then discard.");
            }
            if (!profiles.deleteDraft(draft.id())) {
                throw new InvalidInputException("The draft changed while you were discarding it. Reload the page.");
            }
        });
    }

    /**
     * "Lower the bar" from the dashboard: a draft (new, or the existing one) with {@code criterion} as a
     * nice-to-have, and the interview skills from it too. Same guards as an edit: not while the AI redrafts,
     * and the result must pass the profile rules. Never approves; the recruiter does that on the goal page.
     */
    public RoleProfile relaxMustHave(long goalId, String criterion) {
        refuseWhileRedrafting(goalId);
        return tx.execute(status -> {
            RoleProfile draft = startNewVersion(goalId);
            MustHaveRelaxation.Relaxed relaxed = MustHaveRelaxation.relax(draft.criteria(), draft.interviewSpec(), criterion)
                    .orElseThrow(() -> new InvalidInputException("'" + criterion + "' cannot be relaxed in the current"
                            + " draft: it is not a must-have there, it is the last one, or the AI interview would be"
                            + " left without a must-have skill."));
            HiringGoal goal = goals.find(goalId).orElseThrow();
            List<String> problems = ProfileRules.check(new ProfileDraft(goal.role(), goal.targetHires(), goal.deadline(),
                    relaxed.criteria(), draft.roundPlan(), relaxed.spec()));
            if (!problems.isEmpty()) {
                throw new InvalidInputException(problems);
            }
            profiles.updateDraft(draft.id(), relaxed.criteria(), draft.roundPlan(), relaxed.spec());
            return profiles.find(goalId, draft.version()).orElseThrow();
        });
    }

    private void refuseWhileRedrafting(long goalId) {
        if (goals.find(goalId).map(goal -> goal.aiDraftStatus() == AiDraftStatus.DRAFTING).orElse(false)) {
            // A redraft is about to replace this draft; an edit or approval now would be overwritten or race it.
            throw new InvalidInputException("The AI is redrafting this profile. Wait for it to finish.");
        }
    }

    private RoleProfile currentDraft(long goalId) {
        refuseWhileRedrafting(goalId);
        RoleProfile latest = latest(goalId);
        if (latest.isApproved()) {
            throw new InvalidInputException("Version " + latest.version()
                    + " is approved and cannot change. Start a new version to edit.");
        }
        return latest;
    }

    private RoleProfile latest(long goalId) {
        return profiles.findLatest(goalId)
                .orElseThrow(() -> new InvalidInputException("This goal has no role profile yet."));
    }
}
