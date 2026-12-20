package com.hireline.app.candidate;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.hireline.app.InvalidInputException;
import com.hireline.app.scheduling.BookingLinks;
import com.hireline.app.goal.RoundPlans;
import com.hireline.app.interview.InterviewSession;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.RejectionFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.candidate.StageRules;
import com.hireline.core.interview.Decision;
import com.hireline.core.interview.Interview;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.RejectionFeedbackDrafts;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.profile.PlanInUse;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;

/**
 * A recruiter moves a candidate (design rules 3 and 4). {@link StageRules} decides what is allowed and what
 * each move needs; this saves the move and its audit line together, and only if the candidate is still
 * where the recruiter saw them.
 */
@Service
public class MoveStage {

    private final CandidateRepository candidates;
    private final RoleProfileRepository profiles;
    private final RoundPlans roundPlans;
    private final InterviewRepository interviews;
    private final StageEventRepository events;
    private final InterviewerRepository interviewers;
    private final TransactionTemplate tx;
    private final StageEmails stageEmails;
    private final RejectionFeedbackDrafts feedbackDrafts;
    private final BookingLinks bookingLinks;
    private final InterviewSession interviewSession;

    public MoveStage(CandidateRepository candidates, RoleProfileRepository profiles, RoundPlans roundPlans,
                     InterviewRepository interviews, StageEventRepository events, InterviewerRepository interviewers,
                     TransactionTemplate tx, StageEmails stageEmails, BookingLinks bookingLinks, RejectionFeedbackDrafts feedbackDrafts,
                     InterviewSession interviewSession) {
        this.interviewSession = interviewSession;
        this.feedbackDrafts = feedbackDrafts;
        this.stageEmails = stageEmails;
        this.bookingLinks = bookingLinks;
        this.candidates = candidates;
        this.profiles = profiles;
        this.roundPlans = roundPlans;
        this.interviews = interviews;
        this.events = events;
        this.interviewers = interviewers;
        this.tx = tx;
    }

    /** One possible move, with what it needs, for the candidate page. */
    public record Option(Stage to, Round round, boolean needsReason, boolean override, boolean needsInterviewer,
                         boolean roundNotes) {
    }

    /** Everything the candidate page shows about stages. */
    public record Options(Stage stage, Round currentRound, PlanInUse plan, Integer planVersion, Decision recommendation,
                          List<Option> moves, List<Interviewer> interviewers, List<StageEvent.Logged> history) {
    }

    public Options options(long candidateId) {
        Candidate candidate = candidate(candidateId);
        Plan plan = plan(candidate);
        StageRules.Context ctx = context(candidate, plan);
        List<Option> moves = StageRules.allowedMoves(ctx).stream().map(to -> {
            boolean override = StageRules.isOverride(ctx, to);
            return new Option(to, round(plan, to), StageRules.needsReason(ctx, to, override), override,
                    StageRules.isHumanRound(ctx.plan(), to),
                    StageRules.isHumanRound(ctx.plan(), to) || to == Stage.OFFER);
        }).toList();
        return new Options(candidate.stage(), round(plan, candidate.stage()), plan == null ? null : plan.inUse(),
                plan == null ? null : plan.version(), ctx.recommendation(), moves, interviewers.findActive(),
                events.findByCandidate(candidateId));
    }

    /**
     * A recruiter's move. SCREENED → ROUND_1 is refused here: entering round 1 is the AI interview invite,
     * so it only happens through {@link #enterAiInterview}, which the invite calls with the interview it creates.
     *
     * @param expectedFrom the stage the recruiter saw; if the candidate has moved since, nothing happens
     * @param reason       the reason, or round notes for moves into human rounds and OFFER; may be blank when not required
     */
    public void move(long candidateId, Stage expectedFrom, Stage to, String reason, Long interviewerId) {
        move(candidateId, expectedFrom, to, reason, interviewerId, null);
    }

    /**
     * @param feedback for a reject: feedback for the candidate, sent in the rejection email (the recruiter's edit of
     *                 the AI's draft); ignored for other moves and for someone the rejection email does not reach
     */
    public void move(long candidateId, Stage expectedFrom, Stage to, String reason, Long interviewerId, String feedback) {
        if (expectedFrom == Stage.SCREENED && to == Stage.ROUND_1) {
            throw new InvalidInputException("Use \"Invite to AI interview\" to move a screened candidate into round 1.");
        }
        // A browser sends line breaks as CRLF but its maxlength counts them as one: count as the recruiter saw it.
        String forCandidate = to == Stage.REJECTED && feedback != null && !feedback.isBlank()
                ? feedback.replace("\r\n", "\n").strip() : null;
        if (forCandidate != null && forCandidate.length() > RejectionFeedback.MAX_TEXT) {
            throw new InvalidInputException("The feedback for the candidate is over " + RejectionFeedback.MAX_TEXT
                    + " characters. Shorten it.");
        }
        apply(candidateId, expectedFrom, to, reason, interviewerId, forCandidate);
    }

    /**
     * SCREENED → ROUND_1, for the AI interview invite only: it calls this inside the transaction that creates
     * the interview and queues its email, so no candidate is ever in round 1 without an invite.
     */
    public void enterAiInterview(long candidateId) {
        apply(candidateId, Stage.SCREENED, Stage.ROUND_1, "Invited to the AI interview", null, null);
    }

    private void apply(long candidateId, Stage expectedFrom, Stage to, String reason, Long interviewerId, String feedback) {
        Long reopened = tx.execute(status -> {
            Candidate candidate = candidate(candidateId);
            if (candidate.stage() != expectedFrom) {
                throw new InvalidInputException("This candidate is now in " + candidate.stage()
                        + ", not " + expectedFrom + ". Reload the page and try again.");
            }
            Plan plan = plan(candidate);
            StageRules.Context ctx = context(candidate, plan);
            StageRules.Check check = StageRules.check(ctx, to, reason, interviewerId != null);
            if (!check.ok()) {
                throw new InvalidInputException(check.problems());
            }
            if (interviewerId != null && interviewers.find(interviewerId).filter(Interviewer::active).isEmpty()) {
                throw new InvalidInputException("Choose an active interviewer.");
            }

            boolean moved = expectedFrom == Stage.SCREENED && to == Stage.ROUND_1
                    // Pin the plan they follow from now on, so a newer plan never changes their remaining rounds.
                    ? candidates.enterRoundOne(candidateId, plan.version(), plan.inUse().source())
                    : candidates.moveStage(candidateId, expectedFrom, to);
            if (!moved) {
                throw new InvalidInputException("This candidate was just moved by someone else. Reload the page.");
            }
            Decision recommendation = expectedFrom == Stage.ROUND_1 ? ctx.recommendation() : null;
            events.record(new StageEvent(candidateId, expectedFrom, to, Actor.RECRUITER,
                    reasonOrDefault(reason, recommendation, to), recommendation, check.override(), interviewerId,
                    StageEvent.Source.MANUAL));
            // Same transaction: a move that fails sends nothing and books nothing.
            Interviewer interviewer = interviewerId == null ? null : interviewers.find(interviewerId).orElseThrow();
            Booking bookingLink = bookingLinks.afterMove(candidateId, to, interviewer);
            stageEmails.afterMove(candidate, to, round(plan, to), interviewer, bookingLink, feedback);
            feedbackDrafts.delete(candidateId); // a draft is for the stage it was written in, never a later reject
            if (expectedFrom == Stage.ROUND_1) {
                // Round 1 is over for them: an unused or unfinished AI interview no longer opens (QA review, 20 Dec).
                interviews.closeOpen(candidateId);
            } else if (expectedFrom == Stage.REJECTED && to == Stage.ROUND_1) {
                return interviews.reopenClosed(candidateId).orElse(null); // undoing a mistaken reject gives it back
            }
            return null;
        });
        // After the commit: a message the reject left waiting gets its reply, or one at the limit ends and is scored.
        if (reopened != null) {
            interviewSession.resume(reopened);
        }
    }

    /** Every audit line has a reason (design rule 4): when the box was optional and left empty, say so plainly. */
    private static String reasonOrDefault(String reason, Decision recommendation, Stage to) {
        if (reason != null && !reason.isBlank()) {
            return reason.strip();
        }
        // Only advancing an ADVANCE follows a recommendation; a reject always needs a reason, BORDERLINE is the recruiter's call.
        return recommendation == Decision.ADVANCE && to != Stage.REJECTED
                ? "Followed the AI interview's recommendation (ADVANCE)." : "No reason given.";
    }

    /** The plan in use and the profile version it comes from. */
    private record Plan(PlanInUse inUse, int version) {
    }

    /** Their pinned plan, or (before round 1) the plan of the latest approved profile they would be pinned to. */
    private Plan plan(Candidate candidate) {
        RoleProfile profile = candidate.roundPlanVersion() != null
                ? profiles.find(candidate.goalId(), candidate.roundPlanVersion()).orElseThrow()
                : profiles.findLatestApproved(candidate.goalId()).orElse(null);
        return profile == null ? null : new Plan(roundPlans.inUse(profile), profile.version());
    }

    private StageRules.Context context(Candidate candidate, Plan plan) {
        Stage rejectedFrom = candidate.stage() == Stage.REJECTED
                ? events.rejectedFrom(candidate.id()).orElse(null) : null;
        return new StageRules.Context(candidate.stage(), plan == null ? null : plan.inUse().plan(), rejectedFrom,
                candidate.stage() == Stage.ROUND_1 ? recommendation(candidate.id()) : null);
    }

    /**
     * The rule's recommendation from the candidate's latest AI interview only. After a re-invite the new
     * interview counts, and until it is scored there is no recommendation: an older verdict never stands in.
     */
    private Decision recommendation(long candidateId) {
        return interviews.findByCandidate(candidateId).stream()
                .findFirst()
                .map(Interview::decision)
                .orElse(null);
    }

    private static Round round(Plan plan, Stage stage) {
        if (plan == null || !stage.isRound() || stage.roundNumber() > plan.inUse().plan().size()) {
            return null;
        }
        RoundPlan rounds = plan.inUse().plan();
        return rounds.round(stage.roundNumber());
    }

    private Candidate candidate(long id) {
        return candidates.find(id).orElseThrow(() -> new InvalidInputException("No candidate " + id));
    }
}
