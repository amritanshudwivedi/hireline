package com.hireline.adapter.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.server.ResponseStatusException;

import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.UploadResumes;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeFactRepository;

/** Resume upload (on the goal page) and the candidate page. */
@Controller
class CandidateController {

    private final UploadResumes uploadResumes;
    private final GoalRepository goals;
    private final CandidateRepository candidates;
    private final ResumeFactRepository facts;

    CandidateController(UploadResumes uploadResumes, GoalRepository goals, CandidateRepository candidates,
                        ResumeFactRepository facts) {
        this.uploadResumes = uploadResumes;
        this.goals = goals;
        this.candidates = candidates;
        this.facts = facts;
    }

    @PostMapping("/goals/{goalId}/candidates")
    String upload(@PathVariable long goalId, @RequestParam(name = "files", required = false) List<MultipartFile> files,
                  RedirectAttributes redirect) {
        goals.find(goalId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No goal " + goalId));
        List<UploadResumes.ResumeFile> resumeFiles = files == null ? List.of()
                : files.stream().map(CandidateController::toResumeFile).toList();
        try {
            UploadResumes.Result result = uploadResumes.upload(goalId, resumeFiles);
            if (result.uploaded() > 0) {
                redirect.addFlashAttribute("uploadMessage",
                        result.uploaded() + " resume(s) uploaded. The AI is reading them.");
            }
            redirect.addFlashAttribute("uploadProblems", result.problems());
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("uploadProblems", e.problems());
        }
        return "redirect:/goals/" + goalId + "#candidates";
    }

    @GetMapping("/candidates/{id}")
    String view(@PathVariable long id, Model model) {
        Candidate candidate = candidates.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No candidate " + id));
        model.addAttribute("candidate", candidate);
        model.addAttribute("goal", goals.find(candidate.goalId()).orElseThrow());
        model.addAttribute("facts", facts.findByCandidate(id));
        return "candidates/view";
    }

    private static UploadResumes.ResumeFile toResumeFile(MultipartFile file) {
        try {
            String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
            return new UploadResumes.ResumeFile(name, file.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read upload " + file.getOriginalFilename(), e);
        }
    }
}
