package com.hireline.adapter.web;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.hireline.app.InvalidInputException;
import com.hireline.app.manager.DecideAsManager;
import com.hireline.app.manager.SendManagerMessage;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.manager.ManagerTurn;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ManagerRepository;

/**
 * The hiring manager's private page for one goal (no login, like the interviewer's): a chat with an assistant that
 * answers from the app's data and proposes shortlists and passes, and the proposals to confirm with a reason.
 */
@Controller
class ManagerController {

    record DecisionRow(ManagerDecision decision, Candidate candidate) {
    }

    private final ManagerRepository manager;
    private final GoalRepository goals;
    private final CandidateRepository candidates;
    private final SendManagerMessage send;
    private final DecideAsManager decide;

    ManagerController(ManagerRepository manager, GoalRepository goals, CandidateRepository candidates,
                      SendManagerMessage send, DecideAsManager decide) {
        this.manager = manager;
        this.goals = goals;
        this.candidates = candidates;
        this.send = send;
        this.decide = decide;
    }

    @GetMapping("/manager/{token}")
    String page(@PathVariable String token, Model model) {
        long goalId = goalId(token);
        manager.markMovedStale(goalId); // a proposal for someone who moved since is not offered to confirm
        model.addAttribute("token", token);
        model.addAttribute("goal", goals.find(goalId).orElseThrow());
        List<ManagerTurn> turns = manager.turns(goalId);
        model.addAttribute("turns", turns);
        model.addAttribute("answering", turns.stream().anyMatch(t -> t.status() == ManagerTurn.Status.ANSWERING));
        List<ManagerDecision> all = manager.decisions(goalId);
        Map<Long, Candidate> byId = candidates.findByGoal(goalId).stream()
                .collect(Collectors.toMap(Candidate::id, Function.identity()));
        List<DecisionRow> rows = all.stream().filter(d -> byId.containsKey(d.candidateId()))
                .map(d -> new DecisionRow(d, byId.get(d.candidateId()))).toList();
        model.addAttribute("proposed", rows.stream().filter(r -> r.decision().status() == ManagerDecision.Status.PROPOSED).toList());
        model.addAttribute("decided", rows.stream().filter(r -> r.decision().status() == ManagerDecision.Status.CONFIRMED).toList());
        model.addAttribute("maxMessage", ManagerTurn.MAX_MESSAGE);
        // A problem with a proposal that is no longer waiting (it went stale, or was decided): shown above the list.
        Object problemFor = model.getAttribute("decisionId");
        model.addAttribute("decisionGone", problemFor != null && rows.stream().noneMatch(r ->
                r.decision().status() == ManagerDecision.Status.PROPOSED && problemFor.equals(r.decision().id())));
        return "manager/chat";
    }

    @PostMapping("/manager/{token}/message")
    String message(@PathVariable String token, @RequestParam String message, RedirectAttributes redirect) {
        try {
            send.send(goalId(token), message);
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("problem", e.getMessage());
            redirect.addFlashAttribute("draft", message);
        }
        return "redirect:/manager/" + token;
    }

    @PostMapping("/manager/{token}/decisions/{id}")
    String decide(@PathVariable String token, @PathVariable long id, @RequestParam String action,
                  @RequestParam(required = false) String reason, RedirectAttributes redirect) {
        long goalId = goalId(token);
        try {
            if ("confirm".equals(action)) {
                decide.confirm(goalId, id, reason);
            } else {
                decide.dismiss(goalId, id);
            }
        } catch (InvalidInputException e) {
            redirect.addFlashAttribute("decisionProblem", e.getMessage());
            redirect.addFlashAttribute("decisionId", id);
            redirect.addFlashAttribute("decisionReason", reason);
        }
        return "redirect:/manager/" + token;
    }

    private long goalId(String token) {
        return manager.goalForToken(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
