package com.hireline.adapter.web;

import java.util.List;
import java.util.Map;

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
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.core.goal.HiringGoal;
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

    private final CreateGoal createGoal;
    private final ReviewRoleProfile review;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final CandidateRepository candidates;

    GoalController(CreateGoal createGoal, ReviewRoleProfile review,
                   GoalRepository goals, RoleProfileRepository profiles, CandidateRepository candidates) {
        this.createGoal = createGoal;
        this.review = review;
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
    String create(@RequestParam String rawText, Model model) {
        try {
            return "redirect:/goals/" + createGoal.create(rawText).id();
        } catch (InvalidInputException e) {
            model.addAttribute("problems", e.problems());
            model.addAttribute("rawText", rawText);
            return "goals/new";
        }
    }

    @GetMapping("/goals/{id}")
    String view(@PathVariable long id, Model model) {
        HiringGoal goal = goal(id);
        RoleProfile profile = profiles.findLatest(id).orElse(null);
        ProfileForm form = profile != null && !profile.isApproved() ? ProfileForm.from(goal, profile) : null;
        return render(goal, profile, form, List.of(), null, model);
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
            return render(goal(id), profiles.findLatest(id).orElse(null), form, e.problems(), approvedBy, model);
        }
    }

    /** Just the candidate list, for the goal page to refresh while the AI reads resumes. */
    @GetMapping("/goals/{id}/candidates")
    String candidateList(@PathVariable long id, Model model) {
        goal(id);
        model.addAttribute("candidates", candidates.findByGoal(id));
        model.addAttribute("goalId", id);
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
        model.addAttribute("form", form);
        model.addAttribute("problems", problems);
        model.addAttribute("approvedBy", approvedBy);
        // Candidates section: resumes are read against the latest approved version, even while a newer draft exists.
        model.addAttribute("approvedProfile", profiles.findLatestApproved(goal.id()).orElse(null));
        model.addAttribute("candidates", candidates.findByGoal(goal.id()));
        model.addAttribute("goalId", goal.id());
        return "goals/view";
    }

    private HiringGoal goal(long id) {
        return goals.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No goal " + id));
    }
}
