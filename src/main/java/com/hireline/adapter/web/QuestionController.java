package com.hireline.adapter.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.hireline.app.InvalidInputException;
import com.hireline.app.qa.AskAboutTheJob;
import com.hireline.core.candidate.CandidateQuestion;

/** The candidate's Q&A page (step 11): /ask/{token}, the private link in their emails. */
@Controller
class QuestionController {

    private final AskAboutTheJob qa;

    QuestionController(AskAboutTheJob qa) {
        this.qa = qa;
    }

    @GetMapping("/ask/{token}")
    String page(@PathVariable String token, Model model) {
        return render(token, "", List.of(), model);
    }

    @PostMapping("/ask/{token}")
    String ask(@PathVariable String token, @RequestParam(defaultValue = "") String question, Model model) {
        if (qa.page(token).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            qa.ask(token, question);
            return "redirect:/ask/" + token + "#latest";
        } catch (InvalidInputException e) {
            return render(token, question, e.problems(), model);
        }
    }

    /** The recruiter replied to a passed-on question by email (from the candidate page). */
    @PostMapping("/candidates/{id}/questions/{questionId}/replied")
    String replied(@PathVariable long id, @PathVariable long questionId) {
        qa.markReplied(id, questionId);
        return "redirect:/candidates/" + id + "#questions";
    }

    private String render(String token, String question, List<String> problems, Model model) {
        AskAboutTheJob.Page page = qa.page(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("page", page);
        model.addAttribute("token", token);
        model.addAttribute("question", question);
        model.addAttribute("problems", problems);
        model.addAttribute("maxLength", CandidateQuestion.MAX_LENGTH);
        model.addAttribute("sourcesLine", (java.util.function.Function<CandidateQuestion, String>) AskAboutTheJob::sourcesLine);
        return "ask/view";
    }
}
