package com.hireline.adapter.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.DraftRejectionFeedback;
import com.hireline.app.manager.ManagerLinks;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.candidate.RetryScreening;
import com.hireline.app.candidate.SaveRoundFeedback;
import com.hireline.app.candidate.StageEmails;
import com.hireline.app.candidate.UploadResumes;
import com.hireline.app.email.CancelEmail;
import com.hireline.app.email.SendEmailNow;
import com.hireline.app.email.RetryEmail;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.app.interview.RetryInterviewScoring;
import com.hireline.app.interviewer.InterviewerLinks;
import com.hireline.app.interviewer.SuggestInterviewer;
import com.hireline.app.qa.AskAboutTheJob;
import com.hireline.app.qa.QaLinks;
import com.hireline.app.scheduling.BookingLinks;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateQuestion;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.RejectionFeedbackDraft;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.scoring.ResumeScore;

/** Resume upload (on the goal page) and the candidate page. */
@Controller
class CandidateController {

    private final UploadResumes uploadResumes;
    private final GoalRepository goals;
    private final CandidateRepository candidates;
    private final ResumeFactRepository facts;
    private final ResumeScoreRepository scores;
    private final RoleProfileRepository profiles;
    private final EmailOutbox emails;
    /** Where HireLine's own links start: only those become buttons in an email's HTML preview (EmailHtml). */
    @org.springframework.beans.factory.annotation.Value("${hireline.public-base-url}")
    private String publicBaseUrl;
    private final RetryEmail retryEmail;
    private final RetryScreening retryScreening;
    private final InviteToInterview inviteToInterview;
    private final RetryInterviewScoring retryInterviewScoring;
    private final InterviewRepository interviews;
    private final MoveStage moveStage;
    private final BookingLinks bookingLinks;
    private final Labels labels;
    private final SaveRoundFeedback saveFeedback;
    private final RoundFeedbackRepository roundFeedback;
    private final InterviewerRepository interviewers;
    private final CancelEmail cancelEmail;
    private final SendEmailNow sendEmailNow;
    private final SuggestInterviewer suggest;
    private final InterviewerLinks interviewerLinks;
    private final AskAboutTheJob qa;
    private final QaLinks qaLinks;
    private final DraftRejectionFeedback draftFeedback;

    private final ManagerLinks managerLinks;

    CandidateController(UploadResumes uploadResumes, GoalRepository goals, CandidateRepository candidates,
                        ResumeFactRepository facts, ResumeScoreRepository scores, RoleProfileRepository profiles,
                        EmailOutbox emails, RetryEmail retryEmail, RetryScreening retryScreening,
                        InviteToInterview inviteToInterview, RetryInterviewScoring retryInterviewScoring,
                        InterviewRepository interviews, MoveStage moveStage, BookingLinks bookingLinks,
                        Labels labels, SaveRoundFeedback saveFeedback, RoundFeedbackRepository roundFeedback,
                        InterviewerRepository interviewers, CancelEmail cancelEmail, SuggestInterviewer suggest,
                        InterviewerLinks interviewerLinks, AskAboutTheJob qa, QaLinks qaLinks,
                        DraftRejectionFeedback draftFeedback, ManagerLinks managerLinks, SendEmailNow sendEmailNow) {
        this.sendEmailNow = sendEmailNow;
        this.managerLinks = managerLinks;
        this.draftFeedback = draftFeedback;
        this.qa = qa;
        this.qaLinks = qaLinks;
        this.suggest = suggest;
        this.interviewerLinks = interviewerLinks;
        this.cancelEmail = cancelEmail;
        this.labels = labels;
        this.saveFeedback = saveFeedback;
        this.roundFeedback = roundFeedback;
        this.interviewers = interviewers;
        this.moveStage = moveStage;
        this.bookingLinks = bookingLinks;
        this.inviteToInterview = inviteToInterview;
        this.retryInterviewScoring = retryInterviewScoring;
        this.interviews = interviews;
        this.retryScreening = retryScreening;
        this.uploadResumes = uploadResumes;
        this.goals = goals;
        this.candidates = candidates;
        this.facts = facts;
        this.scores = scores;
        this.profiles = profiles;
        this.emails = emails;
        this.retryEmail = retryEmail;
    }

    /** Invite to the AI role-play (or show the open invite). A screened candidate moves to round 1. */
    @PostMapping("/candidates/{id}/interview")
    String invite(@PathVariable long id, Model model) {
        try {
            inviteToInterview.invite(id);
            return "redirect:/candidates/" + id + "#interview";
        } catch (InvalidInputException e) {
            return render(id, model, e.problems());
        }
    }

    /** A recruiter's stage move. from is the stage the page showed, so a stale page moves no one. */
    @PostMapping("/candidates/{id}/stage")
    String move(@PathVariable long id, @RequestParam Stage from, @RequestParam Stage to,
                @RequestParam(required = false) String reason, @RequestParam(required = false) Long interviewerId,
                @RequestParam(required = false) String feedback, Model model) {
        try {
            moveStage.move(id, from, to, reason, interviewerId, feedback);
            return "redirect:/candidates/" + id + "#stage";
        } catch (InvalidInputException e) {
            if (to == Stage.REJECTED) { // keep what they typed, in the open Reject form
                model.addAttribute("rejectOpen", true);
                model.addAttribute("rejectReason", reason);
                model.addAttribute("rejectFeedback", feedback);
            }
            return render(id, model, e.problems());
        }
    }

    /** Where the draft stands, as the Reject form's script reads it (it fills the box without reloading the page). */
    public record FeedbackDraftView(String status, String draft) {
    }

    /**
     * "Draft with AI" in the Reject form, from its script: the AI drafts feedback for the candidate in the background
     * (rule 5); the script then polls the GET below. Nothing the recruiter typed is sent or lost.
     */
    @PostMapping("/candidates/{id}/rejection-feedback")
    @ResponseBody
    FeedbackDraftView draftRejectionFeedback(@PathVariable long id) {
        draftFeedback.start(id).ifPresent(run -> draftFeedback.draftInBackground(id, run));
        return feedbackDraft(id);
    }

    @GetMapping("/candidates/{id}/rejection-feedback")
    @ResponseBody
    FeedbackDraftView feedbackDraft(@PathVariable long id) {
        return draftFeedback.current(id)
                .map(d -> new FeedbackDraftView(d.status().name(), d.status() == RejectionFeedbackDraft.Status.DONE ? d.draft() : null))
                .orElse(new FeedbackDraftView("NONE", null));
    }

    /**
     * One email's HTML part, as the sender builds it (EmailHtml), for the preview frame on the candidate page. Only an
     * email of this candidate; the frame is sandboxed, and the header below stops any script even if opened directly.
     */
    @GetMapping(value = "/candidates/{id}/emails/{emailId}/html", produces = "text/html;charset=UTF-8")
    @ResponseBody
    org.springframework.http.ResponseEntity<String> emailHtml(@PathVariable long id, @PathVariable long emailId) {
        return emails.findByCandidate(id).stream().filter(e -> e.id() == emailId).findFirst()
                .map(e -> org.springframework.http.ResponseEntity.ok()
                        .header("Content-Security-Policy", "sandbox; default-src 'none'; style-src 'unsafe-inline'")
                        .body(com.hireline.core.email.EmailHtml.render(e.subject(), e.body(), publicBaseUrl)))
                .orElseGet(() -> org.springframework.http.ResponseEntity.notFound().build());
    }

    /** The interviewer's feedback on the human round the candidate is in: saved without a move. */
    @PostMapping("/candidates/{id}/feedback")
    String saveFeedback(@PathVariable long id, @RequestParam Stage round, @RequestParam(required = false) String feedback,
                        Model model) {
        try {
            saveFeedback.save(id, round, feedback);
            return "redirect:/candidates/" + id + "#stage";
        } catch (InvalidInputException e) {
            return render(id, model, e.problems());
        }
    }

    @PostMapping("/candidates/{id}/interviews/{interviewId}/score/retry")
    String retryInterviewScoring(@PathVariable long id, @PathVariable long interviewId) {
        try {
            retryInterviewScoring.retry(interviewId);
        } catch (InvalidInputException e) {
            // Not failed any more: the page shows the current state.
        }
        return "redirect:/candidates/" + id + "#interview";
    }

    /** Have the AI read a failed resume again; back to the goal's list or the candidate page. */
    @PostMapping("/candidates/{id}/screening/retry")
    String retryScreening(@PathVariable long id, @RequestParam(defaultValue = "candidate") String back) {
        Candidate candidate = candidates.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No candidate " + id));
        try {
            retryScreening.retry(id);
        } catch (InvalidInputException e) {
            // Not failed any more: the page shows the current state.
        }
        return "goal".equals(back) ? "redirect:/goals/" + candidate.goalId() + "?view=list#candidates" : "redirect:/candidates/" + id;
    }

    /** Stops an email that has not gone yet. Only this candidate's own emails. */
    @PostMapping("/candidates/{id}/emails/{emailId}/cancel")
    String cancelEmail(@PathVariable long id, @PathVariable long emailId) {
        cancelEmail.cancel(id, emailId);
        return "redirect:/candidates/" + id + "#emails";
    }

    /** "Send now": a stage email waiting out its delay goes on the sender's next run (SendEmailNow). */
    @PostMapping("/candidates/{id}/emails/{emailId}/send-now")
    String sendEmailNow(@PathVariable long id, @PathVariable long emailId) {
        sendEmailNow.sendNow(id, emailId);
        return "redirect:/candidates/" + id + "#emails";
    }

    @PostMapping("/candidates/{id}/emails/{emailId}/retry")
    String retryEmail(@PathVariable long id, @PathVariable long emailId, RedirectAttributes redirect) {
        try {
            retryEmail.retry(id, emailId);
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("emailMessage", e.getMessage());
        }
        return "redirect:/candidates/" + id + "#emails";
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
                        result.uploaded() + (result.uploaded() == 1
                                ? " resume uploaded. The AI is reading it." : " resumes uploaded. The AI is reading them."));
            }
            redirect.addFlashAttribute("uploadProblems", result.problems());
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("uploadProblems", e.problems());
        }
        return "redirect:/goals/" + goalId + "?view=list#candidates"; // the list shows the new resumes being read
    }

    @GetMapping("/candidates/{id}")
    String view(@PathVariable long id, Model model) {
        return render(id, model, List.of());
    }

    /**
     * A line of the History table: a stage move, or a booking or interviewer feedback (neither is a move, so not in
     * stage_event). {@code kind} names the line for tests: history-row, history-booking or history-feedback.
     */
    record HistoryRow(Instant at, StageEvent.Logged move, String booking, String kind) {

        public LocalDateTime localTime() {
            return LocalDateTime.ofInstant(at, ZoneId.systemDefault());
        }
    }

    /** Moves, bookings and interviewer feedback in time order. */
    static List<HistoryRow> history(List<StageEvent.Logged> moves, List<BookingLinks.HistoryEntry> bookings,
                                    List<RoundFeedback> feedback, java.util.function.LongFunction<String> interviewerName) {
        List<HistoryRow> rows = new ArrayList<>();
        moves.forEach(m -> rows.add(new HistoryRow(m.at(), m, null, "history-row")));
        bookings.forEach(b -> rows.add(new HistoryRow(b.at(), null, b.text(), "history-booking")));
        feedback.forEach(f -> rows.add(new HistoryRow(f.createdAt(), null, feedbackLine(f, interviewerName), "history-feedback")));
        rows.sort(Comparator.comparing(HistoryRow::at));
        return rows;
    }

    /** e.g. "Interviewer feedback from Round 3 (Kavya Menon), sent from their page: Strong hire. Calm under pressure." */
    static String feedbackLine(RoundFeedback f, java.util.function.LongFunction<String> interviewerName) {
        StringBuilder text = new StringBuilder("Interviewer feedback from Round ").append(f.forStage().roundNumber());
        if (f.interviewerId() != null) {
            text.append(" (").append(interviewerName.apply(f.interviewerId())).append(")");
        }
        text.append(f.source() == RoundFeedback.Source.INTERVIEWER ? ", sent from their page" : ", entered by the recruiter");
        List<String> parts = new ArrayList<>();
        if (f.verdict() != null) {
            parts.add(f.verdict().label() + ".");
        }
        if (f.feedback() != null) {
            parts.add(f.feedback());
        }
        if (f.transcript() != null) {
            parts.add("(with a transcript)");
        }
        return parts.isEmpty() ? text.toString() : text.append(": ").append(String.join(" ", parts)).toString();
    }

    private String render(long id, Model model, List<String> stageProblems) {
        Candidate candidate = candidates.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No candidate " + id));
        model.addAttribute("candidate", candidate);
        model.addAttribute("feedbackOffered", DraftRejectionFeedback.offered(candidate));
        model.addAttribute("noRejectionEmail", StageEmails.whyNoRejectionEmail(candidate).orElse(null));
        model.addAttribute("feedbackDraft", draftFeedback.current(id).orElse(null));
        model.addAttribute("goal", goals.find(candidate.goalId()).orElseThrow());
        model.addAttribute("facts", facts.findByCandidate(id));
        RoleProfile approved = profiles.findLatestApproved(candidate.goalId()).orElse(null);
        model.addAttribute("approvedProfile", approved);
        model.addAttribute("score", approved == null ? null : scores.find(id, approved.version()).orElse(null));
        model.addAttribute("emails", emails.findByCandidate(id));
        var candidateInterviews = interviews.findByCandidate(id);
        model.addAttribute("interviews", candidateInterviews);
        model.addAttribute("interviewLink", candidateInterviews.isEmpty() ? null
                : inviteToInterview.link(candidateInterviews.getFirst()));
        MoveStage.Options stages = moveStage.options(id);
        model.addAttribute("stages", stages);
        var bookings = bookingLinks.forCandidate(id);
        model.addAttribute("bookings", bookings);
        List<RoundFeedback> feedback = roundFeedback.findByCandidate(id);
        model.addAttribute("history", history(stages.history(), bookingLinks.history(id), feedback,
                interviewerId -> interviewers.find(interviewerId).map(i -> i.name()).orElse("interviewer " + interviewerId)));
        // Feedback for this visit to the round they are in (saved since they last entered it, so an undo back
        // into the round starts again), newest first; and where they are inside that round.
        Instant entered = stages.history().stream().filter(logged -> logged.event().to() == candidate.stage())
                .reduce((first, second) -> second).map(StageEvent.Logged::at).orElse(Instant.MIN);
        List<RoundFeedback> thisRound = feedback.stream()
                .filter(f -> f.forStage() == candidate.stage() && f.createdAt().isAfter(entered)).toList();
        model.addAttribute("roundFeedback", thisRound);
        // The interviewer's newest verdict stays in view even when the recruiter adds a note after it.
        model.addAttribute("feedbackShown", java.util.stream.Stream.of(RoundFeedback.Source.INTERVIEWER, RoundFeedback.Source.RECRUITER)
                .flatMap(source -> thisRound.stream().filter(f -> f.source() == source).findFirst().stream()).toList());
        String assigned = stages.history().stream()
                .filter(logged -> logged.event().to() == candidate.stage() && logged.interviewerName() != null)
                .reduce((first, second) -> second).map(StageEvent.Logged::interviewerName).orElse(null);
        CandidatePage.InRound inRound = CandidatePage.inRound(candidate.stage(), bookings.isEmpty() ? null : bookings.getFirst(),
                !thisRound.isEmpty(), assigned, Instant.now());
        model.addAttribute("inRound", inRound);
        // Per human round the candidate can move into: the interviewers ranked in code (role fit, skills, how busy
        // their week is), the top one's reason shown, and picked by default only when their role fits.
        Map<Stage, Long> suggested = new java.util.EnumMap<>(Stage.class);
        Map<Stage, String> reasons = new java.util.EnumMap<>(Stage.class);
        stages.moves().stream().filter(m -> m.round() != null && m.needsInterviewer()).forEach(m -> {
            var ranked = suggest.rank(m.round());
            Long pick = CandidatePage.suggestedInterviewer(ranked);
            if (pick != null) {
                suggested.put(m.to(), pick);
            }
            if (!ranked.isEmpty()) {
                reasons.put(m.to(), ranked.getFirst().reason());
            }
        });
        model.addAttribute("suggestedInterviewers", suggested);
        model.addAttribute("suggestionReasons", reasons);
        model.addAttribute("upcoming", suggest.upcoming());
        // The round's interviewer (picked on the move into it), for "Copy interviewer link".
        var roundInterviewer = stages.history().stream()
                .filter(logged -> logged.event().to() == candidate.stage() && logged.event().interviewerId() != null)
                .reduce((first, second) -> second)
                .flatMap(logged -> interviewers.find(logged.event().interviewerId())).orElse(null);
        model.addAttribute("roundInterviewer", inRound == null ? null : roundInterviewer);
        model.addAttribute("interviewerLink", roundInterviewer == null ? null : interviewerLinks.link(roundInterviewer));
        model.addAttribute("stageProblems", stageProblems);
        // Plain words (docs/ui-declutter-plan.md): the plan names the rounds; the Next line and timeline.
        RoundPlan plan = stages.plan() == null ? null : stages.plan().plan();
        ResumeScore score = (ResumeScore) model.getAttribute("score");
        model.addAttribute("plan", plan);
        // Questions from the candidate's Q&A page: the passed-on ones first, they wait for the recruiter.
        List<CandidateQuestion> asked = qa.forCandidate(candidate.id());
        long waiting = asked.stream().filter(q -> q.status() == CandidateQuestion.Status.FOR_RECRUITER).count();
        model.addAttribute("questions", asked.stream().sorted(Comparator.comparing(
                (CandidateQuestion q) -> q.status() != CandidateQuestion.Status.FOR_RECRUITER)
                .thenComparing(CandidateQuestion::createdAt, Comparator.reverseOrder())).toList());
        model.addAttribute("questionsWaiting", waiting);
        model.addAttribute("askLink", qaLinks.link(candidate));
        model.addAttribute("sourcesLine", (java.util.function.Function<CandidateQuestion, String>) AskAboutTheJob::sourcesLine);
        String next = CandidatePage.next(candidate, score,
                candidateInterviews.isEmpty() ? null : candidateInterviews.getFirst(), stages,
                inRound, plan, labels);
        // The recruiter replies in the app (we email it), or from their own mail and marks it replied.
        model.addAttribute("next", waiting == 0 ? next : next + " Also: " + (waiting == 1
                ? candidate.name() + " asked something the AI could not answer: type your reply under Questions below "
                        + "(we email it to them)."
                : candidate.name() + " asked " + waiting + " things the AI could not answer: type your replies under "
                        + "Questions below (we email them)."));
        model.addAttribute("timeline", CandidatePage.timeline(candidate.stage(), plan, stages.history(), labels));
        // The hiring manager's decision from their chat: recorded, not a move. The recruiter acts on it.
        managerLinks.pending(candidate).ifPresent(d -> {
            model.addAttribute("managerDecision", d);
            model.addAttribute("next", model.getAttribute("next") + " The hiring manager " + d.decision().verb() + " "
                    + candidate.name() + (d.decision() == ManagerDecision.Kind.SHORTLIST
                    ? ": move them on below if you agree." : ": reject them below if you agree."));
        });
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
