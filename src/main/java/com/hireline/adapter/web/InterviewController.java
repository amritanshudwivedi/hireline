package com.hireline.adapter.web;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.hireline.app.InvalidInputException;
import com.hireline.app.interview.InterviewSession;
import com.hireline.app.interview.InterviewSettings;
import com.hireline.core.interview.Interview;

/**
 * The candidate's interview page (no login: the private link is the key). It never shows scores,
 * the rubric or the recommendation.
 */
@Controller
class InterviewController {

    private final InterviewSession session;
    private final InterviewSettings settings;

    InterviewController(InterviewSession session, InterviewSettings settings) {
        this.session = session;
        this.settings = settings;
    }

    @GetMapping("/interview/{token}")
    String page(@PathVariable String token, Model model) {
        return render(token, List.of(), "", model, "interview/view");
    }

    /** Just the chat (and the Finish button), refreshed by the page while the AI is replying. */
    @GetMapping("/interview/{token}/chat")
    String chat(@PathVariable String token, Model model) {
        return render(token, List.of(), "", model, "interview/view :: chat");
    }

    @PostMapping("/interview/{token}/start")
    String start(@PathVariable String token, @RequestParam(defaultValue = "false") boolean consent, Model model) {
        try {
            session.start(token, consent);
            return "redirect:/interview/" + token;
        } catch (InvalidInputException e) {
            return render(token, e.problems(), "", model, "interview/view");
        }
    }

    @PostMapping("/interview/{token}/messages")
    String send(@PathVariable String token, @RequestParam(defaultValue = "") String message, Model model) {
        try {
            session.send(token, message);
            return "redirect:/interview/" + token + "#bottom";
        } catch (InvalidInputException e) {
            return render(token, e.problems(), message, model, "interview/view");
        }
    }

    @PostMapping("/interview/{token}/finish")
    String finish(@PathVariable String token, Model model) {
        try {
            session.finish(token);
            return "redirect:/interview/" + token;
        } catch (InvalidInputException e) {
            return render(token, e.problems(), "", model, "interview/view");
        }
    }

    private String render(String token, List<String> problems, String draft, Model model, String view) {
        Interview interview = session.open(token).orElse(null);
        model.addAttribute("interview", interview);
        model.addAttribute("problems", problems);
        model.addAttribute("draft", draft);
        if (interview != null) {
            model.addAttribute("spec", session.spec(interview));
            model.addAttribute("maxTurns", settings.maxCandidateTurns());
            model.addAttribute("maxMinutes", settings.maxDuration().toMinutes());
            model.addAttribute("turnsLeft", settings.maxCandidateTurns() - interview.candidateTurns());
            model.addAttribute("minutesLeft", interview.startedAt() == null ? settings.maxDuration().toMinutes()
                    : Math.max(0, settings.maxDuration().minus(Duration.between(interview.startedAt(), Instant.now())).toMinutes()));
            model.addAttribute("expired", interview.status().name().equals("PENDING")
                    && interview.expiresAt().isBefore(Instant.now()));
        }
        return view;
    }
}
