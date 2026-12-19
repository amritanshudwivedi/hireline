package com.hireline.adapter.web;

import java.util.List;
import java.util.Locale;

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

    /**
     * Everyone, and below, one interviewer's schedule picked from a dropdown. Read-only for the recruiter: the verdict
     * and notes are the interviewer's own, sent from their page.
     */
    @GetMapping("/interviewers")
    String list(@RequestParam(required = false) Long interviewer, @RequestParam(required = false) String tab,
                Model model) {
        var upcoming = suggest.upcoming();
        model.addAttribute("rows", interviewers.findAll().stream()
                .map(i -> new Row(i, upcoming.getOrDefault(i.id(), 0), links.link(i))).toList());
        model.addAttribute("selected", interviewer);
        InterviewerRounds.Page schedule = interviewer == null ? null : rounds.forInterviewer(interviewer)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("schedule", schedule);
        if (schedule != null) {
            InterviewerRounds.Page.Tab shown = tab(tab);
            model.addAttribute("tab", shown.name());
            model.addAttribute("items", shown == InterviewerRounds.Page.Tab.UPCOMING ? schedule.upcoming() : schedule.completed());
        }
        return "interviewers/list";
    }

    @GetMapping("/interviewer/{token}")
    String page(@PathVariable String token, @RequestParam(required = false) String tab,
                @RequestParam(required = false) Long c, @RequestParam(required = false) Long b, Model model) {
        // A link to one candidate (?c= without a tab, e.g. the demo guide) opens the tab they are on.
        return render(token, tab == null && c != null ? tabOf(token, c) : tab(tab), c, b, null, List.of(), model);
    }

    @PostMapping("/interviewer/{token}/feedback")
    String feedback(@PathVariable String token, @RequestParam long candidateId, @RequestParam Stage round,
                    @RequestParam(required = false) HireVerdict verdict, @RequestParam(required = false) String notes,
                    @RequestParam(required = false) String transcript, Model model) {
        try {
            send.send(token, candidateId, round, verdict, notes, transcript);
            return "redirect:/interviewer/" + token + "?tab=" + tabOf(token, candidateId).name().toLowerCase(Locale.ROOT)
                    + "&c=" + candidateId + "#detail";
        } catch (InvalidInputException e) {
            return render(token, tabOf(token, candidateId), candidateId, null, candidateId, e.problems(), model);
        }
    }

    private InterviewerRounds.Page.Tab tabOf(String token, long candidateId) {
        return rounds.forToken(token).map(page -> page.tabOf(candidateId)).orElse(InterviewerRounds.Page.Tab.UPCOMING);
    }

    /** "completed" → COMPLETED; anything else is the default, Upcoming. */
    private static InterviewerRounds.Page.Tab tab(String tab) {
        return "completed".equalsIgnoreCase(tab) ? InterviewerRounds.Page.Tab.COMPLETED : InterviewerRounds.Page.Tab.UPCOMING;
    }

    /**
     * @param pick        the candidate whose details show (?c=); the first row when null
     * @param pickBooking which of their interviews (?b=, a booking id): a candidate can have an older, closed one on
     *                    Completed next to their current one; without it, the current one
     */
    private String render(String token, InterviewerRounds.Page.Tab tab, Long pick, Long pickBooking, Long problemsFor,
                          List<String> problems, Model model) {
        var page = rounds.forToken(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var items = tab == InterviewerRounds.Page.Tab.UPCOMING ? page.upcoming() : page.completed();
        model.addAttribute("page", page);
        model.addAttribute("tab", tab.name());
        model.addAttribute("items", items);
        // The one whose details show: the one picked (on Completed, its current visit before an older one), else the first.
        model.addAttribute("selected", items.stream().filter(i -> pick != null && i.candidate().id() == pick)
                .filter(i -> pickBooking == null || pickBooking.equals(i.bookingId()))
                .min(java.util.Comparator.comparing(i -> !i.inRound()))
                .orElse(items.isEmpty() ? null : items.getFirst()));
        model.addAttribute("token", token);
        model.addAttribute("verdicts", HireVerdict.values());
        model.addAttribute("problemsFor", problemsFor);
        model.addAttribute("problems", problems);
        return "interviewer/view";
    }
}
