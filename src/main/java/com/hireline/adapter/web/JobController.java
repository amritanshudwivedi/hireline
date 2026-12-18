package com.hireline.adapter.web;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.ApplyForJob;
import com.hireline.app.candidate.DeleteMyData;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;

/**
 * Pages for candidates (no login): the job page, and "delete my data".
 * They show only what a candidate may see: criteria names, never weights or scores.
 */
@Controller
class JobController {

    private final ApplyForJob applyForJob;
    private final DeleteMyData deleteMyData;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;

    JobController(ApplyForJob applyForJob, DeleteMyData deleteMyData, GoalRepository goals,
                  RoleProfileRepository profiles) {
        this.applyForJob = applyForJob;
        this.deleteMyData = deleteMyData;
        this.goals = goals;
        this.profiles = profiles;
    }

    /** Every open job, for candidates. */
    @GetMapping("/jobs")
    String list(Model model) {
        model.addAttribute("jobs", goals.findOpen(LocalDate.now()));
        return "jobs/list";
    }

    @GetMapping("/jobs/{goalId}")
    String job(@PathVariable long goalId, Model model) {
        return render(goalId, "", "", List.of(), model);
    }

    @PostMapping("/jobs/{goalId}")
    String apply(@PathVariable long goalId, @RequestParam(defaultValue = "") String name,
                 @RequestParam(defaultValue = "") String email,
                 @RequestParam(defaultValue = "false") boolean consent,
                 @RequestParam(required = false) MultipartFile resume, Model model) throws IOException {
        try {
            applyForJob.apply(goalId, new ApplyForJob.Application(name, email, consent,
                    resume == null ? null : resume.getOriginalFilename(),
                    resume == null ? null : resume.getBytes()));
            return "redirect:/jobs/" + goalId + "/thanks";
        } catch (InvalidInputException e) {
            return render(goalId, name, email, e.problems(), model);
        }
    }

    @GetMapping("/jobs/{goalId}/thanks")
    String thanks(@PathVariable long goalId, Model model) {
        model.addAttribute("goal", goal(goalId));
        return "jobs/thanks";
    }

    @GetMapping("/privacy/{token}")
    String confirmDelete(@PathVariable String token, Model model) {
        deleteMyData.find(token).ifPresent(candidate -> {
            model.addAttribute("candidate", candidate);
            model.addAttribute("goal", goals.find(candidate.goalId()).orElse(null));
        });
        return "privacy/confirm";
    }

    @PostMapping("/privacy/{token}")
    String delete(@PathVariable String token) {
        deleteMyData.delete(token);
        return "privacy/done";
    }

    private String render(long goalId, String name, String email, List<String> problems, Model model) {
        model.addAttribute("goal", goal(goalId));
        model.addAttribute("open", applyForJob.isOpen(goalId));
        model.addAttribute("profile", profiles.findLatestApproved(goalId).orElse(null));
        model.addAttribute("name", name);
        model.addAttribute("email", email);
        model.addAttribute("problems", problems);
        return "jobs/view";
    }

    private HiringGoal goal(long id) {
        return goals.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No job " + id));
    }
}
