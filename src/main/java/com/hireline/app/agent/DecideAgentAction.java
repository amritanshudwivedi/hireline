package com.hireline.app.agent;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.app.pipeline.BarRelaxation;
import com.hireline.core.agent.AgentAction;
import com.hireline.core.interview.Interview;
import com.hireline.core.port.AgentRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.profile.RoleProfile;

/**
 * The recruiter approves or dismisses an agent proposal (design rule 3). Approving claims it first (PROPOSED →
 * APPROVED, once, so a double click acts once), then checks it still holds and runs it through the same use case
 * a recruiter would use by hand. If it no longer holds, nothing runs and it is marked STALE with the reason.
 */
@Service
public class DecideAgentAction {

    private static final Logger log = LoggerFactory.getLogger(DecideAgentAction.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private final AgentRepository agent;
    private final BarRelaxation barRelaxation;
    private final ReviewRoleProfile review;
    private final InterviewRepository interviews;
    private final InviteToInterview invite;
    private final CandidateRepository candidates;
    private final ZoneId zone;

    public DecideAgentAction(AgentRepository agent, BarRelaxation barRelaxation, ReviewRoleProfile review,
                             InterviewRepository interviews, InviteToInterview invite, CandidateRepository candidates,
                             @Value("${hireline.ui.zone:${hireline.scheduling.zone:Asia/Kolkata}}") String zone) {
        this.agent = agent;
        this.barRelaxation = barRelaxation;
        this.review = review;
        this.interviews = interviews;
        this.invite = invite;
        this.candidates = candidates;
        this.zone = ZoneId.of(zone);
    }

    public AgentAction approve(long actionId) {
        AgentAction action = find(actionId);
        if (!agent.decide(actionId, AgentAction.Status.APPROVED, null)) {
            throw new InvalidInputException("This suggestion was already decided.");
        }
        try {
            String result = switch (action.kind()) {
                case RELAX_MUST_HAVE -> relax(action);
                case INVITE_REMINDER -> remind(action);
            };
            agent.settle(actionId, AgentAction.Status.APPROVED, result);
        } catch (InvalidInputException e) {
            agent.settle(actionId, AgentAction.Status.STALE, e.getMessage());
        } catch (RuntimeException e) {
            // Never left APPROVED with nothing done and no word why; the details go to the log, not the page.
            log.error("Approving agent action {} failed", actionId, e);
            agent.settle(actionId, AgentAction.Status.STALE, "Not done: something went wrong. The app log has the details.");
        }
        return find(actionId);
    }

    public AgentAction dismiss(long actionId) {
        find(actionId);
        if (!agent.decide(actionId, AgentAction.Status.DISMISSED, "Dismissed by the recruiter.")) {
            throw new InvalidInputException("This suggestion was already decided.");
        }
        return find(actionId);
    }

    private String relax(AgentAction action) {
        boolean stillOffered = barRelaxation.suggest(action.goalId()).stream()
                .anyMatch(s -> s.criterion().equals(action.criterion()));
        if (!stillOffered) {
            throw new InvalidInputException("Not done: “" + action.criterion() + "” is no longer a suggested change"
                    + " (the profile or the candidates changed since).");
        }
        RoleProfile draft = review.relaxMustHave(action.goalId(), action.criterion());
        return "Draft v" + draft.version() + " started with “" + action.criterion()
                + "” as a nice-to-have. Approve it on the goal page.";
    }

    private String remind(AgentAction action) {
        long candidateId = action.candidateId();
        interviews.expireUnused(); // a link past its time still PENDING counts as expired, as the agent saw it
        boolean stillWaiting = interviews.expiredUnopened(action.goalId()).stream()
                .anyMatch(e -> e.candidateId() == candidateId);
        if (!stillWaiting) {
            String name = candidates.find(candidateId).map(c -> c.name()).orElse("The candidate");
            throw new InvalidInputException("Not done: " + name + " is no longer waiting on an expired invite"
                    + " (moved, or invited again).");
        }
        Interview created = invite.invite(candidateId);
        return "New invite sent; the link is valid until " + DAY.format(created.expiresAt().atZone(zone)) + ".";
    }

    private AgentAction find(long actionId) {
        return agent.findAction(actionId).orElseThrow(() -> new InvalidInputException("No such suggestion."));
    }
}
