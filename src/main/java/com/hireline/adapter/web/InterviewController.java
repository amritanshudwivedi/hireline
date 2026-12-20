package com.hireline.adapter.web;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.hireline.app.InvalidInputException;
import com.hireline.app.interview.InterviewSession;
import com.hireline.app.interview.InterviewSettings;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStatus;

/**
 * The candidate's interview page (no login: the private link is the key). It never shows scores,
 * the rubric or the recommendation.
 */
@Controller
class InterviewController {

    private final InterviewSession session;
    private final InterviewSettings settings;
    /** Only under the demo profile. */
    private final ObjectProvider<DemoSampleAnswers> sampleAnswers;

    InterviewController(InterviewSession session, InterviewSettings settings,
                        ObjectProvider<DemoSampleAnswers> sampleAnswers) {
        this.session = session;
        this.settings = settings;
        this.sampleAnswers = sampleAnswers;
    }

    /** @param sample demo profile only: GOOD, OK or BAD fills the answer box with a ready answer (not sent) */
    @GetMapping("/interview/{token}")
    String page(@PathVariable String token, @RequestParam(required = false) String sample, Model model) {
        var filled = sample == null ? Optional.<DemoSampleAnswers.Sample>empty() : session.open(token)
                .filter(interview -> interview.status() == InterviewStatus.IN_PROGRESS && !interview.awaitingBuyer())
                .filter(interview -> samples(interview) != null)
                .flatMap(interview -> samples(interview).answer(interview, sample));
        filled.ifPresent(s -> model.addAttribute("sampleAiWritten", s.aiWritten()));
        return render(token, List.of(), filled.map(DemoSampleAnswers.Sample::text).orElse(""), model, "interview/view");
    }

    /** The demo's sample answers when they apply to this interview (demo profile and a sales spec), else null. */
    private DemoSampleAnswers samples(Interview interview) {
        DemoSampleAnswers answers = sampleAnswers.getIfAvailable();
        return answers != null && answers.fits(session.spec(interview)) ? answers : null;
    }

    /** Just the chat (and the Finish button), refreshed by the page while the AI is replying. */
    @GetMapping("/interview/{token}/chat")
    String chat(@PathVariable String token, Model model) {
        if (session.open(token).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND); // the fragment has nothing to show
        }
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
        boolean samples = interview != null && interview.status() == InterviewStatus.IN_PROGRESS
                && samples(interview) != null;
        model.addAttribute("samples", samples);
        if (samples && !interview.awaitingBuyer()) {
            samples(interview).prepare(interview, session.spec(interview)); // background; returns at once
        }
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
