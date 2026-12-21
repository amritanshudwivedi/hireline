package com.hireline.app.pipeline;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.hireline.app.pipeline.PipelineForecast.GoalForecast;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interview.Interview;
import com.hireline.core.pipeline.BiggestDrop;
import com.hireline.core.pipeline.Funnel;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.profile.Importance;

/**
 * The dashboard's "Biggest drop" card: where the funnel loses the most people (BiggestDrop.pick), the most common
 * reason there, and one fix, all from saved data with no AI. A use case with no web code, shared with the pipeline
 * agent (get_biggest_drop), so both say the same. The fix is a suggestion: relaxing a must-have only starts a draft
 * the recruiter approves (with its preview), and a fresh invite goes through the agent's approve-first action.
 */
@Service
public class DropReport {

    public enum FixKind { RELAX, REINVITE, REVIEW_ROUND, MORE_APPLICANTS }

    /**
     * @param rate      passed ÷ decided at the step, as it happened
     * @param measured  enough decisions for the forecast to use the step's own rate
     * @param criterion the must-have to relax, for fix RELAX
     */
    public record Card(Stage from, String where, double rate, boolean measured, int decisions, String why, String fix,
                       FixKind fixKind, String criterion) {

        /** Even this, the lowest step, moves at least {@link BiggestDrop#HEALTHY} on: no step is a real drop. */
        public boolean healthy() {
            return rate >= BiggestDrop.HEALTHY;
        }
    }

    private final PipelineForecast pipeline;
    private final CandidateRepository candidates;
    private final StageEventRepository events;
    private final ResumeFactRepository facts;
    private final InterviewRepository interviews;
    private final RoundFeedbackRepository feedback;
    private final BarRelaxation barRelaxation;

    public DropReport(PipelineForecast pipeline, CandidateRepository candidates, StageEventRepository events,
                      ResumeFactRepository facts, InterviewRepository interviews, RoundFeedbackRepository feedback,
                      BarRelaxation barRelaxation) {
        this.barRelaxation = barRelaxation;
        this.pipeline = pipeline;
        this.candidates = candidates;
        this.events = events;
        this.facts = facts;
        this.interviews = interviews;
        this.feedback = feedback;
    }

    /** Empty until a goal has a forecast and a step with enough decisions to say anything. */
    public Optional<Card> forGoal(long goalId) {
        return pipeline.forecast(goalId).flatMap(f -> BiggestDrop.pick(f.forecast().steps()).map(step -> card(goalId, f, step)));
    }

    private Card card(long goalId, GoalForecast f, Funnel.Step step) {
        String where = f.label(step.from()) + " → " + f.label(step.to());
        // Stages are read through the current plan, as the forecast reads them (Funnel.map: the last round stays
        // last), so someone on an older plan with more rounds counts at the step the funnel counts them at.
        int rounds = f.plan().size();
        Map<Integer, Integer> roundsByVersion = new HashMap<>();
        Map<Long, Integer> own = new HashMap<>();
        List<Candidate> rejected = candidates.findByGoal(goalId).stream()
                .filter(c -> c.stage() == Stage.REJECTED)
                .filter(c -> {
                    int theirs = pipeline.ownRounds(c, roundsByVersion);
                    own.put(c.id(), theirs > 0 ? theirs : rounds);
                    return Funnel.map(events.rejectedFrom(c.id()).orElse(null), own.get(c.id()), rounds) == step.from();
                })
                .toList();
        Reason reason = switch (step.kind()) {
            case SCREENING, INVITE -> missedMustHave(f, rejected);
            case AI_INTERVIEW -> aiInterview(goalId, rejected);
            case HUMAN_ROUND -> humanRound(step.from(), rejected, own, rounds);
            case OFFER -> new Reason("No reason is recorded for an offer that did not become a hire.",
                    "Get more people to the offer: share the job link for more applicants.", FixKind.MORE_APPLICANTS, null);
        };
        return new Card(step.from(), where, BiggestDrop.observed(step), step.measured(), step.decided(), reason.why(),
                reason.fix(), reason.kind(), reason.criterion());
    }

    private record Reason(String why, String fix, FixKind kind, String criterion) {
    }

    private Reason missedMustHave(GoalForecast f, List<Candidate> rejected) {
        List<String> mustHaves = f.profile().criteria().stream().filter(c -> c.importance() == Importance.MUST)
                .map(c -> c.name()).toList();
        return BiggestDrop.mostMissedMustHave(mustHaves, rejected.stream().map(c -> facts.findByCandidate(c.id())).toList())
                .map(missed -> relaxable(f.goal().id(), missed.what())
                        ? new Reason(missed.count() + " of " + missed.of() + " rejected here missed \"" + missed.what() + "\".",
                                "Make \"" + missed.what() + "\" a nice-to-have: it starts a draft that shows who changes before you approve.",
                                FixKind.RELAX, missed.what())
                        : new Reason(missed.count() + " of " + missed.of() + " rejected here missed \"" + missed.what() + "\".",
                                "Relaxing it is not suggested (it would add under half a hire, or it is the last must-have of the profile or the AI interview): share the job link for more applicants.",
                                FixKind.MORE_APPLICANTS, null))
                .orElseGet(this::noCommonReason);
    }

    /**
     * The reason comes from the people rejected at this step only: those who never opened their invite, or the skill
     * most often below 3. Invites that expired for people still in Round 1 are not a reason anyone here dropped; they
     * only decide the fix (the agent proposes fresh invites for them).
     */
    private Reason aiInterview(long goalId, List<Candidate> rejected) {
        List<Interview> latest = rejected.stream()
                .map(c -> interviews.findByCandidate(c.id()).stream().max(Comparator.comparingLong(Interview::id)))
                .flatMap(Optional::stream).toList();
        long unopened = latest.stream().filter(i -> i.startedAt() == null).count();
        var weak = BiggestDrop.weakestSkill(latest.stream().map(Interview::skillScores).toList());
        int waiting = interviews.expiredUnopened(goalId).size();
        if (unopened > 0 && (weak.isEmpty() || unopened >= weak.get().count())) {
            String why = unopened + " of " + rejected.size() + " rejected here never opened their invite.";
            return waiting > 0
                    ? new Reason(why, waiting + " in Round 1 now have an expired invite: ask the agent, which proposes fresh ones for your approval.",
                            FixKind.REINVITE, null)
                    : new Reason(why, "Invite people soon after screening, while they are still looking.", FixKind.REVIEW_ROUND, null);
        }
        return weak.map(w -> new Reason(w.count() + " of " + w.of() + " rejected here scored below 3 on \"" + w.what() + "\".",
                        "Check that screening looks for evidence of \"" + w.what() + "\", so fewer reach the interview without it.",
                        FixKind.REVIEW_ROUND, null))
                .orElseGet(this::noCommonReason);
    }

    /** As the dashboard's "lower the bar" offers it: worth enough hires, never the last must-have (BarRelaxation). */
    private boolean relaxable(long goalId, String criterion) {
        return barRelaxation.suggest(goalId).stream().anyMatch(s -> s.criterion().equals(criterion));
    }

    private Reason humanRound(Stage round, List<Candidate> rejected, Map<Long, Integer> own, int rounds) {
        long noHire = rejected.stream().filter(c -> feedback.findByCandidate(c.id()).stream()
                .anyMatch(f -> Funnel.map(f.forStage(), own.get(c.id()), rounds) == round
                        && f.verdict() == HireVerdict.NO_HIRE)).count();
        if (noHire == 0) {
            return noCommonReason();
        }
        return new Reason(noHire + " of " + rejected.size() + " rejected here got a \"Do not hire\" verdict.",
                "Read the interviewers' notes in those candidates' History: if they point to one gap, check that screening looks for it.",
                FixKind.REVIEW_ROUND, null);
    }

    private Reason noCommonReason() {
        return new Reason("No single reason stands out in the saved data.",
                "Get more people into the funnel: share the job link for more applicants.", FixKind.MORE_APPLICANTS, null);
    }
}
