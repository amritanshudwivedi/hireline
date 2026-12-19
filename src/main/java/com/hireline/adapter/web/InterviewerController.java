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
import com.hireline.app.interviewer.InterviewerLinks;
import com.hireline.app.interviewer.InterviewerRounds;
import com.hireline.app.interviewer.SendRoundFeedback;
import com.hireline.app.interviewer.SuggestInterviewer;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.InterviewerRepository;

/**
 * The interviewer's own page (private link, no login): their current rounds, each candidate's resume, and a form
 * for their verdict, notes and transcript. And the recruiter's list of interviewers with those links.
 */
@Controller
class InterviewerController {

    record Row(Interviewer interviewer, int upcoming, String link) {
    }

    private final InterviewerRounds rounds;
    private final SendRoundFeedback send;
    private final InterviewerRepository interviewers;
    private final InterviewerLinks links;
    private final SuggestInterviewer suggest;

    InterviewerController(InterviewerRounds rounds, SendRoundFeedback send, InterviewerRepository interviewers,
                          InterviewerLinks links, SuggestInterviewer suggest) {
        this.rounds = rounds;
        this.send = send;
        this.interviewers = interviewers;
        this.links = links;
        this.suggest = suggest;
    }

    @GetMapping("/interviewers")
    String list(Model model) {
        var upcoming = suggest.upcoming();
        model.addAttribute("rows", interviewers.findAll().stream()
                .map(i -> new Row(i, upcoming.getOrDefault(i.id(), 0), links.link(i))).toList());
        return "interviewers/list";
    }

    @GetMapping("/interviewer/{token}")
    String page(@PathVariable String token, Model model) {
        return render(token, null, List.of(), model);
    }

    @PostMapping("/interviewer/{token}/feedback")
    String feedback(@PathVariable String token, @RequestParam long candidateId, @RequestParam Stage round,
                    @RequestParam(required = false) HireVerdict verdict, @RequestParam(required = false) String notes,
                    @RequestParam(required = false) String transcript, Model model) {
        try {
            send.send(token, candidateId, round, verdict, notes, transcript);
            return "redirect:/interviewer/" + token + "#c" + candidateId;
        } catch (InvalidInputException e) {
            return render(token, candidateId, e.problems(), model);
        }
    }

    private String render(String token, Long problemsFor, List<String> problems, Model model) {
        var page = rounds.forToken(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("page", page);
        model.addAttribute("token", token);
        model.addAttribute("verdicts", HireVerdict.values());
        model.addAttribute("problemsFor", problemsFor);
        model.addAttribute("problems", problems);
        return "interviewer/view";
    }
}
