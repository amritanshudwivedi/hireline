package com.hireline.adapter.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.hireline.app.qa.ReplyToQuestion;
import org.springframework.web.server.ResponseStatusException;

import com.hireline.app.InvalidInputException;
import com.hireline.app.qa.AskAboutTheJob;
import com.hireline.core.candidate.CandidateQuestion;

/** The candidate's Q&A page (step 11): /ask/{token}, the private link in their emails. */
@Controller
class QuestionController {

    private final AskAboutTheJob qa;
    private final ReplyToQuestion replyTo;

    QuestionController(AskAboutTheJob qa, ReplyToQuestion replyTo) {
        this.qa = qa;
        this.replyTo = replyTo;
    }

    /** The recruiter's Questions page: every candidate's questions, in three tabs. */
    @GetMapping("/questions")
    String questions(@RequestParam(required = false) String tab, Model model) {
        AskAboutTheJob.Tab shown = AskAboutTheJob.Tab.of(tab);
        var rows = qa.rows(shown);
        // A refused reply: shown by its form when the question is still on this tab (the redirect jumps there), else
        // at the top with the text that was not sent.
        Object replyFor = model.getAttribute("replyFor");
        model.addAttribute("replyInline", replyFor != null && rows.stream().anyMatch(r -> replyFor.equals(r.question().id())));
        model.addAttribute("tab", shown);
        model.addAttribute("tabs", AskAboutTheJob.Tab.values());
        var counts = qa.counts();
        model.addAttribute("counts", counts);
        model.addAttribute("toReply", counts.get(AskAboutTheJob.Tab.TO_REPLY));
        model.addAttribute("rows", rows);
        model.addAttribute("maxReply", CandidateQuestion.MAX_RECRUITER_REPLY);
        model.addAttribute("sourcesLine", (java.util.function.Function<CandidateQuestion, String>) AskAboutTheJob::sourcesLine);
        return "questions/list";
    }

    /** The recruiter's reply, typed in the app: saved, shown to the candidate and emailed to them. */
    @PostMapping("/candidates/{id}/questions/{questionId}/reply")
    String reply(@PathVariable long id, @PathVariable long questionId, @RequestParam(defaultValue = "") String reply,
                 @RequestParam(required = false) String back, RedirectAttributes flash) {
        try {
            replyTo.reply(id, questionId, reply);
        } catch (InvalidInputException e) {
            flash.addFlashAttribute("replyFor", questionId);
            flash.addFlashAttribute("replyProblems", e.problems());
            flash.addFlashAttribute("replyText", reply);
        }
        return back(id, questionId, back);
    }

    private static String back(long candidateId, long questionId, String back) {
        return "questions".equals(back) ? "redirect:/questions?tab=to-reply#q" + questionId
                : "redirect:/candidates/" + candidateId + "#questions";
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

    /** The recruiter already replied from their own mail (candidate page or Questions page). */
    @PostMapping("/candidates/{id}/questions/{questionId}/replied")
    String replied(@PathVariable long id, @PathVariable long questionId, @RequestParam(required = false) String back) {
        qa.markReplied(id, questionId);
        return back(id, questionId, back);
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
