package com.hireline.adapter.web;

import java.time.LocalDate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
import com.hireline.app.manager.ManagerLinks;
import com.hireline.app.goal.AnswerIntake;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ManageApplications;
import com.hireline.app.goal.RedraftRoleProfile;
import com.hireline.app.goal.RetryDraft;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.goal.RoundPlans;
import com.hireline.app.pipeline.ProfileImpact;
import com.hireline.app.interview.InterviewSpecs;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.interview.CriticalToHire;
import com.hireline.core.interview.Decision;
import com.hireline.core.interview.InterviewStage;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.RoundStatus;
import com.hireline.core.scoring.RankedCandidate;

/**
 * Goal pages. Changes go through the app use cases; plain reads go straight to the repositories
 * (light hexagonal: no use case class just to load a row).
 */
@Controller
class GoalController {

    static final int PAGE_SIZE = 20;

    private final CreateGoal createGoal;
    private final AnswerIntake answerIntake;
    private final ReviewRoleProfile review;
    private final RedraftRoleProfile redraft;
    private final ManageApplications applications;
    private final RetryDraft retryDraft;
    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final RoundPlans roundPlans;
    private final InterviewSpecs specs;
    private final CandidateRepository candidates;
    private final Labels labels;
    private final InterviewRepository interviews;
    private final BookingRepository bookings;
    private final RoundFeedbackRepository roundFeedback;

    private final ManagerLinks managerLinks;

    private final ProfileImpact impact;

    GoalController(CreateGoal createGoal, ReviewRoleProfile review, RedraftRoleProfile redraft,
                   ManageApplications applications, RetryDraft retryDraft, GoalRepository goals,
                   RoleProfileRepository profiles, CandidateRepository candidates, RoundPlans roundPlans,
                   InterviewSpecs specs, Labels labels, InterviewRepository interviews,
                   BookingRepository bookings, RoundFeedbackRepository roundFeedback, AnswerIntake answerIntake,
                   ManagerLinks managerLinks, ProfileImpact impact) {
        this.impact = impact;
        this.managerLinks = managerLinks;
        this.answerIntake = answerIntake;
        this.bookings = bookings;
        this.roundFeedback = roundFeedback;
        this.labels = labels;
        this.interviews = interviews;
        this.specs = specs;
        this.roundPlans = roundPlans;
        this.applications = applications;
        this.retryDraft = retryDraft;
        this.createGoal = createGoal;
        this.review = review;
        this.redraft = redraft;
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
        Map<Long, Integer> hired = candidates.countHiredPerGoal();
        model.addAttribute("rows", goals.findAll().stream()
                .map(goal -> new GoalRow(goal, hired.getOrDefault(goal.id(), 0),
                        GoalStatus.of(goal, latest.get(goal.id()))))
                .toList());
        return "goals/list";
    }

    @GetMapping("/goals/new")
    String newGoal() {
        return "goals/new";
    }

    @PostMapping("/goals")
    String create(@RequestParam String rawText, @RequestParam(defaultValue = "3") int plannedRounds,
                  @RequestParam(defaultValue = "false") boolean askFirst, Model model) {
        try {
            return "redirect:/goals/" + createGoal.create(rawText, plannedRounds, askFirst).id();
        } catch (InvalidInputException e) {
            model.addAttribute("problems", e.problems());
            model.addAttribute("rawText", rawText);
            model.addAttribute("plannedRounds", plannedRounds);
            return "goals/new";
        }
    }

    @GetMapping("/goals/{id}")
    String view(@PathVariable long id, @RequestParam(defaultValue = "1") int page,
                @RequestParam(defaultValue = "board") String view, Model model) {
        HiringGoal goal = goal(id);
        RoleProfile profile = profiles.findLatest(id).orElse(null);
        ProfileForm form = isEditable(goal, profile) ? ProfileForm.from(goal, profile, roundPlans.inUse(profile).plan()) : null;
        addCandidates(id, page, model);
        boolean list = "list".equals(view);
        model.addAttribute("view", list ? "list" : "board");
        if (!list) {
            addBoard(id, model);
        }
        return render(goal, profile, form, List.of(), null, model);
    }

    /** The intake chat: answer the AI's latest question, skip it, or stop and let the AI draft (action=enough). */
    @PostMapping("/goals/{id}/intake")
    String answerIntake(@PathVariable long id, @RequestParam int question, @RequestParam(required = false) String answer,
                        @RequestParam(defaultValue = "answer") String action, Model model) {
        AnswerIntake.Action chosen = switch (action) {
            case "skip" -> AnswerIntake.Action.SKIP;
            case "enough" -> AnswerIntake.Action.ENOUGH;
            default -> AnswerIntake.Action.ANSWER;
        };
        try {
            answerIntake.submit(id, question, answer, chosen);
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            HiringGoal now = goal(id);
            if (now.aiDraftStatus() != AiDraftStatus.QUESTIONS || now.intake().questions().size() != question) {
                return "redirect:/goals/" + id; // already sent (a second press): the page shows where the chat is
            }
            model.addAttribute("intakeProblems", e.problems());
            model.addAttribute("intakeAnswer", answer);
            addCandidates(id, 1, model);
            return render(goal(id), null, null, List.of(), null, model);
        }
    }

    /** Try a failed AI draft again. A repeat click while it runs just shows the page. */
    @PostMapping("/goals/{id}/draft/retry")
    String retryDraft(@PathVariable long id) {
        goal(id);
        try {
            retryDraft.retry(id);
        } catch (InvalidInputException e) {
            // Not failed any more (already retrying or done): the page shows the current state.
        }
        return "redirect:/goals/" + id;
    }

    /** Open or reopen applications (optional last day), or close them now. */
    @PostMapping("/goals/{id}/applications")
    String applications(@PathVariable long id, @RequestParam String action,
                        @RequestParam(required = false) LocalDate closeOn,
                        @RequestParam(required = false) String changedBy, Model model) {
        try {
            if ("close".equals(action)) {
                applications.close(id, changedBy);
            } else {
                applications.open(id, closeOn, changedBy);
            }
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            HiringGoal goal = goal(id);
            RoleProfile profile = profiles.findLatest(id).orElse(null);
            model.addAttribute("applicationProblems", e.problems());
            addCandidates(id, 1, model);
            return render(goal, profile, isEditable(goal, profile) ? ProfileForm.from(goal, profile, roundPlans.inUse(profile).plan()) : null,
                    List.of(), null, model);
        }
    }

    /** The recruiter's corrections to the AI's assumptions; the AI then drafts the profile again. */
    @PostMapping("/goals/{id}/assumptions")
    String redraft(@PathVariable long id, @RequestParam(name = "assumptions", required = false) List<String> lines,
                   Model model) {
        try {
            redraft.redraft(id, lines);
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            HiringGoal goal = goal(id);
            RoleProfile profile = profiles.findLatest(id).orElse(null);
            model.addAttribute("assumptionLines", lines == null ? List.of() : lines);
            model.addAttribute("assumptionProblems", e.problems());
            addCandidates(id, 1, model);
            return render(goal, profile, isEditable(goal, profile) ? ProfileForm.from(goal, profile, roundPlans.inUse(profile).plan()) : null,
                    List.of(), null, model);
        }
    }

    /**
     * One form, three buttons: action=save keeps the draft, action=approve saves then approves, action=change saves
     * then asks the AI to redraft with the manager's request (it keeps the saved edits it is not asked to change).
     */
    @PostMapping("/goals/{id}/profile")
    String save(@PathVariable long id, @ModelAttribute("form") ProfileForm form, BindingResult binding,
                @RequestParam String action, @RequestParam(required = false) String approvedBy,
                @RequestParam(required = false) String instruction, Model model) {
        try {
            if (binding.hasErrors()) {
                throw new InvalidInputException("Check the target hires, weights and deadline: they must be numbers and a date.");
            }
            if ("change".equals(action)) {
                RedraftRoleProfile.checkInstruction(instruction);
            }
            review.saveDraft(id, form.toDraft(), form.jobDescription());
            if ("approve".equals(action)) {
                review.approve(id, approvedBy);
            }
            if ("change".equals(action)) {
                redraft.change(id, instruction);
            }
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            form.removeEmptyRows();
            model.addAttribute("instruction", instruction);
            addCandidates(id, 1, model);
            return render(goal(id), profiles.findLatest(id).orElse(null), form, e.problems(), approvedBy, model);
        }
    }

    /** Just the ranked list (one page), for the goal page to refresh while the AI reads resumes. */
    @GetMapping("/goals/{id}/candidates")
    String candidateList(@PathVariable long id, @RequestParam(defaultValue = "1") int page, Model model) {
        goal(id);
        addCandidates(id, page, model);
        return "goals/view :: candidateList";
    }

    @PostMapping("/goals/{id}/profile/new-version")
    String newVersion(@PathVariable long id) {
        goal(id);
        review.startNewVersion(id);
        return "redirect:/goals/" + id;
    }

    /** "Discard draft": drops the open draft; the approved version stays live (ReviewRoleProfile.discardDraft). */
    @PostMapping("/goals/{id}/profile/discard")
    String discardDraft(@PathVariable long id, Model model) {
        try {
            review.discardDraft(id);
            return "redirect:/goals/" + id;
        } catch (InvalidInputException e) {
            HiringGoal goal = goal(id);
            RoleProfile profile = profiles.findLatest(id).orElse(null);
            addCandidates(id, 1, model);
            return render(goal, profile, isEditable(goal, profile) ? ProfileForm.from(goal, profile, roundPlans.inUse(profile).plan()) : null,
                    e.problems(), null, model);
        }
    }

    private String render(HiringGoal goal, RoleProfile profile, ProfileForm form, List<String> problems,
                          String approvedBy, Model model) {
        model.addAttribute("goal", goal);
        model.addAttribute("profile", profile);
        model.addAttribute("planInUse", profile == null ? null : roundPlans.inUse(profile));
        model.addAttribute("specInUse", profile == null ? null : specs.forProfile(profile));
        model.addAttribute("criticalByRound", profile == null ? Map.of()
                : CriticalToHire.byRound(profile.criteria(), specs.forProfile(profile), roundPlans.inUse(profile).plan()));
        model.addAttribute("parts", InterviewStage.PARTS);
        model.addAttribute("form", form);
        model.addAttribute("problems", problems);
        model.addAttribute("approvedBy", approvedBy);
        if (!model.containsAttribute("intakeProblems")) {
            model.addAttribute("intakeProblems", List.of());
        }
        model.addAttribute("intakeChat", goal.intake() == null ? List.of() : goal.intake().questions());
        model.addAttribute("intakeMax", com.hireline.core.goal.Intake.MAX_QUESTIONS);
        // The assumptions box is editable exactly when the profile form is (a draft, the AI not busy).
        model.addAttribute("assumptionsEditable", form != null);
        if (!model.containsAttribute("assumptionLines")) {
            model.addAttribute("assumptionLines", startingLines(goal));
        }
        model.addAttribute("today", LocalDate.now());
        model.addAttribute("managerLink", managerLinks.link(goal.id()));
        // Who a profile change affects, from saved facts and scores (no AI): the open draft, or the latest version.
        model.addAttribute("draftPreview", profile != null && !profile.isApproved()
                ? impact.draftPreview(goal.id()).orElse(null) : null);
        model.addAttribute("versionChange", profile != null && profile.isApproved()
                ? impact.latestChange(goal.id()).orElse(null) : null);
        if (model.containsAttribute("countsByStage")) {
            model.addAttribute("next", next(goal, profile, form, model));
        }
        if (!model.containsAttribute("applicationProblems")) {
            model.addAttribute("applicationProblems", List.of());
        }
        if (!model.containsAttribute("assumptionProblems")) {
            model.addAttribute("assumptionProblems", List.of());
        }
        return "goals/view";
    }

    /** The recruiter's last corrections, then anything new the AI assumed in its latest draft. */
    private static List<String> startingLines(HiringGoal goal) {
        Set<String> lines = new LinkedHashSet<>(goal.recruiterAssumptions());
        lines.addAll(goal.aiDraftAssumptions());
        return List.copyOf(lines);
    }

    /** A draft can be edited, unless the AI is redrafting it right now. */
    private static boolean isEditable(HiringGoal goal, RoleProfile profile) {
        return profile != null && !profile.isApproved() && goal.aiDraftStatus() != AiDraftStatus.DRAFTING;
    }

    /**
     * One page of the ranking against the latest approved version (even while a newer draft exists).
     * Out-of-range page numbers are clamped.
     */
    private void addCandidates(long goalId, int page, Model model) {
        RoleProfile approved = profiles.findLatestApproved(goalId).orElse(null);
        int total = candidates.countByGoal(goalId);
        int pageCount = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int current = Math.clamp(page, 1, pageCount);
        int offset = (current - 1) * PAGE_SIZE;
        model.addAttribute("goalId", goalId);
        model.addAttribute("approvedProfile", approved);
        model.addAttribute("ranked", approved == null ? List.of()
                : candidates.findRanked(goalId, approved.version(), PAGE_SIZE, offset));
        model.addAttribute("total", total);
        addStageCounts(goalId, approved, model);
        model.addAttribute("page", current);
        model.addAttribute("pageCount", pageCount);
        model.addAttribute("offset", offset);
    }

    /** A card on the candidate board: links to the candidate page; no moves here (they need reasons). */
    record Card(long id, String name, Double score, boolean mustHavesMet, Decision verdict, String roundStatus) {
    }

    /** A board column: one stage along the plan, its label and its cards in ranked order. */
    record Column(Stage stage, String label, List<Card> cards) {
    }

    /**
     * The read-only candidate board (docs/ui-declutter-plan.md): a column per stage along the approved plan,
     * the largest plan any candidate follows; Rejected last. Cards keep the ranked order.
     */
    private void addBoard(long goalId, Model model) {
        RoleProfile approved = (RoleProfile) model.getAttribute("approvedProfile");
        @SuppressWarnings("unchecked")
        List<StageCount> counts = (List<StageCount>) model.getAttribute("stageCounts");
        if (approved == null || counts == null) {
            return;
        }
        Map<Long, Decision> verdicts = interviews.latestDecisions(goalId);
        Map<Long, Booking> latestBookings = bookings.latestByGoal(goalId);
        Set<Long> withFeedback = roundFeedback.feedbackInCurrentRound(goalId);
        Instant now = Instant.now();
        Map<Stage, List<Card>> byStage = new EnumMap<>(Stage.class);
        for (RankedCandidate r : candidates.findRanked(goalId, approved.version(), Integer.MAX_VALUE, 0)) {
            Candidate c = r.candidate();
            byStage.computeIfAbsent(c.stage(), stage -> new ArrayList<>()).add(new Card(c.id(), c.name(),
                    r.score() == null ? null : r.score().score(), r.score() != null && r.score().mustHavesMet(),
                    verdicts.get(c.id()), roundBadge(c, latestBookings.get(c.id()), withFeedback, now)));
        }
        model.addAttribute("board", counts.stream()
                .map(count -> new Column(count.stage(), count.label(), byStage.getOrDefault(count.stage(), List.of())))
                .toList());
    }

    private static String roundBadge(Candidate c, Booking booking, Set<Long> withFeedback, Instant now) {
        RoundStatus status = RoundStatus.of(c.stage(), booking,
                withFeedback.contains(c.id()), now);
        return status == null ? null : CandidatePage.badge(status);
    }

    /** One stage's head count on the goal page: "Round 2: Deal review 3". */
    record StageCount(Stage stage, String label, long count) {
    }

    /**
     * Head counts per stage along the approved round plan (plus Rejected), and the counts the Next line needs.
     * From the goal's candidates, which a goal page lists anyway (goals are small: no paging needed here).
     */
    private void addStageCounts(long goalId, RoleProfile approved, Model model) {
        List<Candidate> all = candidates.findByGoal(goalId);
        Map<Stage, Long> byStage = all.stream().collect(Collectors.groupingBy(Candidate::stage, () -> new EnumMap<>(Stage.class),
                Collectors.counting()));
        RoundPlan plan = approved == null ? null : roundPlans.inUse(approved).plan();
        int rounds = Math.max(plan == null ? 0 : plan.size(),
                byStage.keySet().stream().mapToInt(Stage::roundNumber).max().orElse(0));
        List<Stage> path = new ArrayList<>(List.of(Stage.APPLIED, Stage.SCREENED));
        for (int n = 1; n <= rounds; n++) {
            path.add(Stage.round(n));
        }
        path.addAll(List.of(Stage.OFFER, Stage.HIRED, Stage.REJECTED));
        model.addAttribute("stageCounts", path.stream()
                .map(stage -> new StageCount(stage, labels.stage(stage, plan), byStage.getOrDefault(stage, 0L))).toList());
        model.addAttribute("countsByStage", byStage);
        model.addAttribute("stagePlan", plan);
        model.addAttribute("readingCount", all.stream().filter(c -> c.aiFactsStatus() == AiFactsStatus.EXTRACTING).count());
        model.addAttribute("failedReadingCount", all.stream().filter(c -> c.aiFactsStatus() == AiFactsStatus.FAILED).count());
    }

    /** The goal page's "Next:" line, from what the page already shows (docs/ui-declutter-plan.md). */
    private static String next(HiringGoal goal, RoleProfile profile, ProfileForm form, Model model) {
        if (goal.aiDraftStatus() == AiDraftStatus.ASKING) {
            return "Next: wait while the AI thinks of its next question. This page refreshes on its own.";
        }
        if (goal.aiDraftStatus() == AiDraftStatus.QUESTIONS) {
            return "Next: answer the AI's question below, skip it, or let it draft now.";
        }
        if (goal.aiDraftStatus() == AiDraftStatus.DRAFTING) {
            return "Next: wait while the AI drafts the role profile. This page refreshes on its own.";
        }
        if (goal.aiDraftStatus() == AiDraftStatus.FAILED) {
            return "Next: the AI could not draft the role profile. Try again.";
        }
        RoleProfile approved = (RoleProfile) model.getAttribute("approvedProfile");
        if (form != null && approved == null) {
            return "Next: check the AI's assumptions and criteria, then approve.";
        }
        if (approved == null) {
            return "Next: approve the role profile to start screening.";
        }
        String forCandidates = candidatesNext(model);
        if (form != null) { // a new draft over the live version: the candidates' work goes on meanwhile
            return forCandidates + " The draft v" + profile.version() + " is optional: approve it when it is ready, or discard it.";
        }
        return forCandidates;
    }

    /** What the candidates need next, against the live version (the goal page's Next line once a version is approved). */
    private static String candidatesNext(Model model) {
        @SuppressWarnings("unchecked")
        Map<Stage, Long> counts = (Map<Stage, Long>) model.getAttribute("countsByStage");
        long failed = (Long) model.getAttribute("failedReadingCount");
        long reading = (Long) model.getAttribute("readingCount");
        if (counts == null || counts.isEmpty()) {
            return "Next: upload resumes or share the job link.";
        }
        if (failed > 0) {
            return "Next: " + failed + (failed == 1 ? " resume" : " resumes") + " could not be read. Read them again from the list.";
        }
        if (reading > 0) {
            return "Next: the AI is reading " + reading + (reading == 1 ? " resume." : " resumes.") + " The List view updates on its own.";
        }
        long applied = counts.getOrDefault(Stage.APPLIED, 0L);
        if (applied > 0) {
            return "Next: " + applied + (applied == 1 ? " candidate waits" : " candidates wait") + " for screening. Start with the highest score.";
        }
        long screened = counts.getOrDefault(Stage.SCREENED, 0L);
        if (screened > 0) {
            return "Next: " + screened + (screened == 1 ? " candidate is" : " candidates are") + " screened and waiting for an AI interview invite.";
        }
        return "Next: open a candidate to see what is waiting on you, or upload more resumes.";
    }

    private HiringGoal goal(long id) {
        return goals.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No goal " + id));
    }
}
