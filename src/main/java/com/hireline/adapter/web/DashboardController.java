package com.hireline.adapter.web;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.hireline.app.InvalidInputException;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.agent.AskAgent;
import com.hireline.app.agent.DecideAgentAction;
import com.hireline.app.pipeline.BarRelaxation;
import com.hireline.app.pipeline.DropReport;
import com.hireline.app.pipeline.BarRelaxation.Suggestion;
import com.hireline.app.pipeline.HoursSaved;
import com.hireline.app.pipeline.PipelineForecast;
import com.hireline.app.pipeline.PipelineForecast.GoalForecast;
import com.hireline.core.candidate.Stage;
import com.hireline.core.pipeline.Funnel;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.agent.AgentAction;
import com.hireline.core.port.AgentRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;

/**
 * Phase 6 dashboard: hires against the goal, the gap alert with "lower the bar" suggestions, and the
 * hours-saved estimate. The numbers come from the use cases; this class only picks the goal, words the
 * "Next:" line and formats.
 */
@Controller
public class DashboardController {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final PipelineForecast pipeline;
    private final BarRelaxation barRelaxation;
    private final HoursSaved hoursSaved;
    private final ReviewRoleProfile review;
    private final AgentRepository agent;
    private final AskAgent askAgent;
    private final DecideAgentAction decide;

    private final DropReport drops;

    public DashboardController(GoalRepository goals, RoleProfileRepository profiles, PipelineForecast pipeline,
                               BarRelaxation barRelaxation, HoursSaved hoursSaved, ReviewRoleProfile review,
                               AgentRepository agent, AskAgent askAgent, DecideAgentAction decide, DropReport drops) {
        this.drops = drops;
        this.agent = agent;
        this.askAgent = askAgent;
        this.decide = decide;
        this.goals = goals;
        this.profiles = profiles;
        this.pipeline = pipeline;
        this.barRelaxation = barRelaxation;
        this.hoursSaved = hoursSaved;
        this.review = review;
    }

    /** @param goal which goal; by default the newest one with an approved profile */
    @GetMapping("/dashboard")
    String view(@RequestParam(required = false) Long goal, Model model) {
        List<HiringGoal> all = goals.findAll().stream().sorted(Comparator.comparingLong(HiringGoal::id).reversed())
                .toList();
        Long goalId = goal != null ? goal : all.stream()
                .filter(g -> profiles.findLatestApproved(g.id()).isPresent())
                .map(HiringGoal::id).findFirst().orElse(null);
        model.addAttribute("goals", all);
        model.addAttribute("goalId", goalId);
        Optional<GoalForecast> forecast = goalId == null ? Optional.empty() : pipeline.forecast(goalId);
        List<Suggestion> suggestions = goalId == null ? List.of() : barRelaxation.suggest(goalId);
        model.addAttribute("f", forecast.orElse(null));
        model.addAttribute("outlook", forecast.map(f -> outlook(f.forecast())).orElse(null));
        model.addAttribute("gapAlternatives", forecast.map(f -> gapAlternatives(f.forecast())).orElse(null));
        model.addAttribute("suggestions", suggestions);
        model.addAttribute("drop", goalId == null ? null : drops.forGoal(goalId).orElse(null));
        model.addAttribute("hours", goalId == null ? null : hoursSaved.estimate(goalId));
        List<AgentAction> actions = goalId == null ? List.of() : agent.recentActions(goalId, 10);
        long waiting = actions.stream().filter(a -> a.status() == AgentAction.Status.PROPOSED).count();
        model.addAttribute("agentRun", goalId == null ? null : agent.latestRun(goalId).orElse(null));
        model.addAttribute("agentActions", actions);
        model.addAttribute("agentWaiting", waiting);
        model.addAttribute("next", waiting > 0
                ? "Next: review the agent's " + (waiting == 1 ? "suggestion" : waiting + " suggestions")
                        + " below. Nothing happens until you approve."
                : next(goalId, forecast, suggestions));
        forecast.map(f -> f.goal().deadline()).ifPresent(deadline -> {
            model.addAttribute("deadline", DAY.format(deadline));
            model.addAttribute("daysLeft", ChronoUnit.DAYS.between(LocalDate.now(), deadline));
        });
        return "dashboard/view";
    }

    /**
     * The dashboard's headline in whole people, with its parts spelled out, so "9.5 hires" next to "short by 11" cannot
     * be misread: "5 hired, about 4–5 more expected from people already in the pipeline, so about 11 short of 20".
     * A fractional expectation shows as the two whole numbers around it; the forecast's maths is unchanged.
     */
    static String outlook(Funnel.Forecast fc) {
        double more = Math.max(0, fc.expectedHires() - fc.hired());
        long low = (long) Math.floor(more + 1e-9);
        long high = (long) Math.ceil(more - 1e-9);
        String expected = low == high ? "about " + low : "about " + low + "–" + high;
        String start = fc.hired() + " hired, " + expected + " more expected from people already in the pipeline";
        return fc.isShort() ? start + ", so about " + fc.shortBy() + " short of " + fc.target()
                : start + ", so on track for " + fc.target();
    }

    /**
     * The funnel's one line while short: how many more people at the top of the funnel would close the gap, as
     * alternatives (Funnel.Forecast.neededAt), and whether the rates behind it are measured or assumed. Null when
     * on track, or when no rate leads from those stages to a hire.
     */
    static String gapAlternatives(Funnel.Forecast fc) {
        if (!fc.isShort()) {
            return null;
        }
        List<String> options = new java.util.ArrayList<>();
        Integer applied = fc.neededAt().get(Stage.APPLIED);
        Integer screened = fc.neededAt().get(Stage.SCREENED);
        if (applied != null && applied > 0) {
            options.add("about " + applied + " more " + (applied == 1 ? "applicant" : "applicants"));
        }
        if (screened != null && screened > 0) {
            options.add("about " + screened + " more screened " + (screened == 1 ? "candidate" : "candidates"));
        }
        if (options.isEmpty()) {
            return null;
        }
        long assumed = fc.steps().stream().filter(step -> !step.measured()).count();
        String rates = assumed == 0 ? "measured rates"
                : assumed == fc.steps().size() ? "assumed rates" : "assumed rates for " + assumed + " of " + fc.steps().size() + " steps";
        return "To reach " + fc.target() + " hires you'd need " + String.join(", or ", options) + " (from " + rates + ").";
    }

    /** Phase 7: the agent looks at the goal in the background and proposes actions. */
    @PostMapping("/dashboard/agent")
    String askAgent(@RequestParam long goal, RedirectAttributes redirect) {
        try {
            askAgent.ask(goal);
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("problem", e.getMessage());
        }
        return "redirect:/dashboard?goal=" + goal + "#agent";
    }

    /** Runs the proposal through the same use case a recruiter would use by hand, if it still holds. */
    @PostMapping("/dashboard/agent/actions/{id}/approve")
    String approve(@PathVariable long id, @RequestParam long goal, RedirectAttributes redirect) {
        return decide(goal, redirect, () -> decide.approve(id));
    }

    @PostMapping("/dashboard/agent/actions/{id}/dismiss")
    String dismiss(@PathVariable long id, @RequestParam long goal, RedirectAttributes redirect) {
        return decide(goal, redirect, () -> decide.dismiss(id));
    }

    private String decide(long goal, RedirectAttributes redirect, Runnable action) {
        try {
            action.run();
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("problem", e.getMessage());
        }
        return "redirect:/dashboard?goal=" + goal + "#agent";
    }

    /** Starts a profile draft with the must-have relaxed; the recruiter reviews and approves it on the goal page. */
    @PostMapping("/dashboard/relax")
    String relax(@RequestParam long goal, @RequestParam String criterion, RedirectAttributes redirect) {
        try {
            review.relaxMustHave(goal, criterion);
            return "redirect:/goals/" + goal;
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("problem", e.getMessage());
            return "redirect:/dashboard?goal=" + goal;
        }
    }

    static String next(Long goalId, Optional<GoalForecast> forecast, List<Suggestion> suggestions) {
        if (goalId == null) {
            return "Next: create a hiring goal and approve its role profile.";
        }
        if (forecast.isEmpty()) {
            return "Next: approve this goal's role profile. The forecast needs its bar and round plan.";
        }
        var f = forecast.get().forecast();
        if (f.hired() >= f.target()) {
            return "Next: the goal is met. Close applications on the goal page.";
        }
        if (!f.isShort()) {
            return "Next: on track. Keep moving candidates through the rounds.";
        }
        var blocked = f.blockedAt();
        if (blocked.isPresent()) {
            return "Next: you're short by about " + f.shortBy() + " hires, and nobody has passed "
                    + forecast.get().label(blocked.get().from()) + " → " + forecast.get().label(blocked.get().to())
                    + " yet. Look at that step first: more candidates alone will not close the gap.";
        }
        String more = "add about " + f.neededAt().get(Stage.APPLIED) + " more applicants";
        return "Next: you're short by about " + f.shortBy() + (f.shortBy() == 1 ? " hire. " : " hires. ")
                + (suggestions.isEmpty() ? "To close the gap, " + more + "."
                        : "To close the gap, " + more + ", or relax a must-have below.");
    }
}
