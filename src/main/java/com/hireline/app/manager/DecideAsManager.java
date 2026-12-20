package com.hireline.app.manager;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hireline.app.InvalidInputException;
import com.hireline.app.email.QueueEmail;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.email.EmailKind;
import com.hireline.core.interview.CandidateInput;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ManagerRepository;

/**
 * The manager confirms or dismisses a proposal. Confirming records their decision with their reason and emails the
 * recruiter (MANAGER_DECISION, template, outbox), in one transaction. It never moves a stage: the recruiter does,
 * through the usual rules (a move into a human round needs an interviewer, and sends the candidate an email).
 */
@Service
public class DecideAsManager {

    private final ManagerRepository manager;
    private final CandidateRepository candidates;
    private final GoalRepository goals;
    private final QueueEmail queueEmail;
    private final String recruiterEmail;
    private final String publicBaseUrl;
    private final Finalists finalists;

    public DecideAsManager(ManagerRepository manager, CandidateRepository candidates, GoalRepository goals,
                           QueueEmail queueEmail, Finalists finalists,
                           @Value("${hireline.recruiter-email}") String recruiterEmail,
                           @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.finalists = finalists;
        this.manager = manager;
        this.candidates = candidates;
        this.goals = goals;
        this.queueEmail = queueEmail;
        this.recruiterEmail = recruiterEmail;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    /** A refusal writes nothing, except marking a proposal STALE, which must stay: hence no rollback for it. */
    @Transactional(noRollbackFor = InvalidInputException.class)
    public void confirm(long goalId, long decisionId, String reason) {
        ManagerDecision d = proposal(goalId, decisionId);
        String why = reason == null ? "" : CandidateInput.clean(reason).strip();
        if (why.isEmpty()) {
            throw new InvalidInputException("Add your reason: the recruiter sees it with your decision.");
        }
        if (why.length() > ManagerDecision.MAX_REASON) {
            throw new InvalidInputException("Keep the reason under " + ManagerDecision.MAX_REASON + " characters.");
        }
        Candidate candidate = candidates.find(d.candidateId()).orElseThrow();
        // Only finalists get a decision; a proposal made before that rule, or for someone no longer one, is stale.
        // Someone who moved since says so first, as below.
        if (!finalists.of(goalId).contains(candidate.id())) {
            if (movedStale(goalId, decisionId)) {
                throw movedSince(candidate);
            }
            manager.close(decisionId, ManagerDecision.Status.STALE);
            throw new InvalidInputException(candidate.name() + " is not a finalist (now " + ManagerTools.stage(candidate.stage())
                    + "): the manager decides only on people who finished their last round, so this proposal no longer applies.");
        }
        if (!manager.confirm(decisionId, why)) {
            // Moved since the proposal (the manager decided on what they saw then), or decided meanwhile.
            if (movedStale(goalId, decisionId)) {
                throw movedSince(candidate);
            }
            throw new InvalidInputException("This proposal was already decided.");
        }
        String role = goals.find(goalId).map(g -> g.role()).orElse("the role");
        boolean shortlist = d.decision() == ManagerDecision.Kind.SHORTLIST;
        queueEmail.queue(candidate.id(), recruiterEmail, EmailKind.MANAGER_DECISION, null, Map.of(
                "decision", d.decision().verb(),
                "candidateName", candidate.name(),
                "role", role,
                "stage", ManagerTools.stage(candidate.stage()),
                "reason", why,
                "nextStep", shortlist ? "move them to Offer on their page, if you agree."
                        : "reject them with a reason on their page, if you agree.",
                "candidatePage", publicBaseUrl + "/candidates/" + candidate.id()), Duration.ZERO);
    }

    /**
     * Marks the goal's proposals for people who moved as STALE, then says whether this one is: from its own status
     * only, so another candidate's stale proposal never reads as this one's.
     */
    private boolean movedStale(long goalId, long decisionId) {
        manager.markMovedStale(goalId);
        return manager.findDecision(decisionId).map(ManagerDecision::status).orElse(null) == ManagerDecision.Status.STALE;
    }

    private static InvalidInputException movedSince(Candidate candidate) {
        return new InvalidInputException(candidate.name() + " has moved since (now "
                + ManagerTools.stage(candidate.stage()) + "), so this proposal no longer applies.");
    }

    public void dismiss(long goalId, long decisionId) {
        proposal(goalId, decisionId);
        manager.close(decisionId, ManagerDecision.Status.DISMISSED);
    }

    private ManagerDecision proposal(long goalId, long decisionId) {
        ManagerDecision d = manager.findDecision(decisionId).filter(x -> x.goalId() == goalId)
                .orElseThrow(() -> new InvalidInputException("No such proposal."));
        if (d.status() != ManagerDecision.Status.PROPOSED) {
            throw new InvalidInputException("This proposal was already decided.");
        }
        return d;
    }
}
