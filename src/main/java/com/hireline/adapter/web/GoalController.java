package com.hireline.adapter.web;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.hireline.app.InvalidInputException;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ManageApplications;
import com.hireline.app.goal.RedraftRoleProfile;
import com.hireline.app.goal.RetryDraft;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.goal.RoundPlans;
import com.hireline.app.interview.InterviewSpecs;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.interview.CriticalToHire;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.RoleProfile;

/**
 * Goal pages. Changes go through the app use cases; plain reads go straight to the repositories
 * (light hexagonal: no use case class just to load a row).
 */
@Controller
class GoalController {

    static final int PAGE_SIZE = 20;

    private final CreateGoal createGoal;
    private final ReviewRoleProfile review;
    private final RedraftRoleProfile redraft;
    private final ManageApplications applications;
    private final RetryDraft retryDraft;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final RoundPlans roundPlans;
    private final InterviewSpecs specs;
    private final CandidateRepository candidates;

    GoalController(CreateGoal createGoal, ReviewRoleProfile review, RedraftRoleProfile redraft,
                   ManageApplications applications, RetryDraft retryDraft, GoalRepository goals,
                   RoleProfileRepository profiles, CandidateRepository candidates, RoundPlans roundPlans,
                   InterviewSpecs specs) {
        this.specs = specs;
        this.roundPlans = roundPlans;
        this.applications = applications;
        this.retryDraft = retryDraft;
        this.createGoal = createGoal;
        this.review = review;
        this.redraft = redraft;
        this.goals = goals;
        this.profiles = profiles;
        this.candidates = candidates;
    }

    @GetMapping("/")
    String home() {
        return "redirect:/goals";
    }

    /** Newest first. Sorting and paging are planned for later. */
    @GetMapping("/goals")
    String list(Model model) {
        Map<Long, RoleProfile> latest = profiles.findLatestPerGoal();
        model.addAttribute("rows", goals.findAll().stream()
                .map(goal -> new GoalRow(goal, GoalStatus.of(goal, latest.get(goal.id()))))
                .toList());
        return "goals/list";
    }

    @GetMapping("/goals/new")
    String newGoal() {
        return "goals/new";
    }

    @PostMapping("/goals")
    String create(@RequestParam String rawText, @RequestParam(defaultValue = "3") int plannedRounds, Model model) {
        try {
            return "redirect:/goals/" + createGoal.create(rawText, plannedRounds).id();
        } catch (InvalidInputException e) {
            model.addAttribute("problems", e.problems());
            model.addAttribute("rawText", rawText);
            model.addAttribute("plannedRounds", plannedRounds);
            return "goals/new";
        }
    }

    @GetMapping("/goals/{id}")
    String view(@PathVariable long id, @RequestParam(defaultValue = "1") int page, Model model) {
        HiringGoal goal = goal(id);
        RoleProfile profile = profiles.findLatest(id).orElse(null);
        ProfileForm form = isEditable(goal, profile) ? ProfileForm.from(goal, profile, roundPlans.inUse(profile).plan()) : null;
        addCandidates(id, page, model);
        return render(goal, profile, form, List.of(), null, model);
    }

    /** Try a failed AI draft again. A repeat click while it runs just shows the page. */
    @PostMapping("/goals/{id}/draft/retry")
    String retryDraft(@PathVariable long id) {
        goal(id);
        try {
            retryDraft.retry(id);
        } catch (InvalidInputException e) {
            // Not failed any more (already retrying or done): the page shows the current state.
        }
        return "redirect:/goals/" + id;
    }

    /** Open or reopen applications (optional last day), or close them now. */
    @PostMapping("/goals/{id}/applications")
    String applications(@PathVariable long id, @RequestParam String action,
                        @RequestParam(required = false) LocalDate closeOn,
                        @RequestParam(required = false) String changedBy, Model model) {
        try {
            if ("close".equals(action)) {
                applications.close(id, changedBy);
            } else {
                applications.open(id, closeOn, changedBy);
            }
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            HiringGoal goal = goal(id);
            RoleProfile profile = profiles.findLatest(id).orElse(null);
            model.addAttribute("applicationProblems", e.problems());
            addCandidates(id, 1, model);
            return render(goal, profile, isEditable(goal, profile) ? ProfileForm.from(goal, profile, roundPlans.inUse(profile).plan()) : null,
                    List.of(), null, model);
        }
    }

    /** The recruiter's corrections to the AI's assumptions; the AI then drafts the profile again. */
    @PostMapping("/goals/{id}/assumptions")
    String redraft(@PathVariable long id, @RequestParam(name = "assumptions", required = false) List<String> lines,
                   Model model) {
        try {
            redraft.redraft(id, lines);
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            HiringGoal goal = goal(id);
            RoleProfile profile = profiles.findLatest(id).orElse(null);
            model.addAttribute("assumptionLines", lines == null ? List.of() : lines);
            model.addAttribute("assumptionProblems", e.problems());
            addCandidates(id, 1, model);
            return render(goal, profile, isEditable(goal, profile) ? ProfileForm.from(goal, profile, roundPlans.inUse(profile).plan()) : null,
                    List.of(), null, model);
        }
    }

    /** One form, two buttons: action=save keeps the draft, action=approve saves then approves. */
    @PostMapping("/goals/{id}/profile")
    String save(@PathVariable long id, @ModelAttribute("form") ProfileForm form, BindingResult binding,
                @RequestParam String action, @RequestParam(required = false) String approvedBy, Model model) {
        try {
            if (binding.hasErrors()) {
                throw new InvalidInputException("Check the target hires, weights and deadline: they must be numbers and a date.");
            }
            review.saveDraft(id, form.toDraft());
            if ("approve".equals(action)) {
                review.approve(id, approvedBy);
            }
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            form.removeEmptyRows();
            addCandidates(id, 1, model);
            return render(goal(id), profiles.findLatest(id).orElse(null), form, e.problems(), approvedBy, model);
        }
    }

    /** Just the ranked list (one page), for the goal page to refresh while the AI reads resumes. */
    @GetMapping("/goals/{id}/candidates")
    String candidateList(@PathVariable long id, @RequestParam(defaultValue = "1") int page, Model model) {
        goal(id);
        addCandidates(id, page, model);
        return "goals/view :: candidateList";
    }

    @PostMapping("/goals/{id}/profile/new-version")
    String newVersion(@PathVariable long id) {
        goal(id);
        review.startNewVersion(id);
        return "redirect:/goals/" + id;
    }

    private String render(HiringGoal goal, RoleProfile profile, ProfileForm form, List<String> problems,
                          String approvedBy, Model model) {
        model.addAttribute("goal", goal);
        model.addAttribute("profile", profile);
        model.addAttribute("planInUse", profile == null ? null : roundPlans.inUse(profile));
        model.addAttribute("specInUse", profile == null ? null : specs.forProfile(profile));
        model.addAttribute("criticalByRound", profile == null ? Map.of()
                : CriticalToHire.byRound(profile.criteria(), specs.forProfile(profile), roundPlans.inUse(profile).plan()));
        model.addAttribute("parts", InterviewStage.PARTS);
        model.addAttribute("form", form);
        model.addAttribute("problems", problems);
        model.addAttribute("approvedBy", approvedBy);
        // The assumptions box is editable exactly when the profile form is (a draft, the AI not busy).
        model.addAttribute("assumptionsEditable", form != null);
        if (!model.containsAttribute("assumptionLines")) {
            model.addAttribute("assumptionLines", startingLines(goal));
        }
        model.addAttribute("today", LocalDate.now());
        if (!model.containsAttribute("applicationProblems")) {
            model.addAttribute("applicationProblems", List.of());
        }
        if (!model.containsAttribute("assumptionProblems")) {
            model.addAttribute("assumptionProblems", List.of());
        }
        return "goals/view";
    }

    /** The recruiter's last corrections, then anything new the AI assumed in its latest draft. */
    private static List<String> startingLines(HiringGoal goal) {
        Set<String> lines = new LinkedHashSet<>(goal.recruiterAssumptions());
        lines.addAll(goal.aiDraftAssumptions());
        return List.copyOf(lines);
    }

    /** A draft can be edited, unless the AI is redrafting it right now. */
    private static boolean isEditable(HiringGoal goal, RoleProfile profile) {
        return profile != null && !profile.isApproved() && goal.aiDraftStatus() != AiDraftStatus.DRAFTING;
    }

    /**
     * One page of the ranking against the latest approved version (even while a newer draft exists).
     * Out-of-range page numbers are clamped.
     */
    private void addCandidates(long goalId, int page, Model model) {
        RoleProfile approved = profiles.findLatestApproved(goalId).orElse(null);
        int total = candidates.countByGoal(goalId);
        int pageCount = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int current = Math.clamp(page, 1, pageCount);
        int offset = (current - 1) * PAGE_SIZE;
        model.addAttribute("goalId", goalId);
        model.addAttribute("approvedProfile", approved);
        model.addAttribute("ranked", approved == null ? List.of()
                : candidates.findRanked(goalId, approved.version(), PAGE_SIZE, offset));
        model.addAttribute("total", total);
        model.addAttribute("page", current);
        model.addAttribute("pageCount", pageCount);
        model.addAttribute("offset", offset);
    }

    private HiringGoal goal(long id) {
        return goals.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No goal " + id));
    }
}
