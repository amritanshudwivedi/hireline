package com.hireline.app.pipeline;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.hireline.app.interview.InterviewSpecs;
import com.hireline.app.pipeline.PipelineForecast.GoalForecast;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.interview.Interview;
import com.hireline.core.pipeline.BiggestDrop;
import com.hireline.core.pipeline.Funnel;
import com.hireline.core.pipeline.MustHaveRelaxation;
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
    }

    private final PipelineForecast pipeline;
    private final CandidateRepository candidates;
    private final StageEventRepository events;
    private final ResumeFactRepository facts;
    private final InterviewRepository interviews;
    private final RoundFeedbackRepository feedback;
    private final InterviewSpecs specs;

    public DropReport(PipelineForecast pipeline, CandidateRepository candidates, StageEventRepository events,
                      ResumeFactRepository facts, InterviewRepository interviews, RoundFeedbackRepository feedback,
                      InterviewSpecs specs) {
        this.pipeline = pipeline;
        this.candidates = candidates;
        this.events = events;
        this.facts = facts;
        this.interviews = interviews;
        this.feedback = feedback;
        this.specs = specs;
    }

    /** Empty until a goal has a forecast and a step with enough decisions to say anything. */
    public Optional<Card> forGoal(long goalId) {
        return pipeline.forecast(goalId).flatMap(f -> BiggestDrop.pick(f.forecast().steps()).map(step -> card(goalId, f, step)));
    }

    private Card card(long goalId, GoalForecast f, Funnel.Step step) {
        String where = f.label(step.from()) + " → " + f.label(step.to());
        List<Candidate> rejected = candidates.findByGoal(goalId).stream()
                .filter(c -> c.stage() == Stage.REJECTED && events.rejectedFrom(c.id()).orElse(null) == step.from())
                .toList();
        Reason reason = switch (step.kind()) {
            case SCREENING, INVITE -> missedMustHave(f, rejected);
            case AI_INTERVIEW -> aiInterview(goalId, rejected);
            case HUMAN_ROUND -> humanRound(step.from(), rejected);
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
                .map(missed -> MustHaveRelaxation.relax(f.profile().criteria(), specs.forProfile(f.profile()), missed.what()).isPresent()
                        ? new Reason(missed.count() + " of " + missed.of() + " rejected here missed \"" + missed.what() + "\".",
                                "Make \"" + missed.what() + "\" a nice-to-have: it starts a draft that shows who changes before you approve.",
                                FixKind.RELAX, missed.what())
                        : new Reason(missed.count() + " of " + missed.of() + " rejected here missed \"" + missed.what() + "\".",
                                "It cannot be relaxed (the last must-have, or the AI interview needs it): share the job link for more applicants.",
                                FixKind.MORE_APPLICANTS, null))
                .orElseGet(this::noCommonReason);
    }

    private Reason aiInterview(long goalId, List<Candidate> rejected) {
        int expired = interviews.expiredUnopened(goalId).size();
        var weak = BiggestDrop.weakestSkill(rejected.stream()
                .map(c -> interviews.findByCandidate(c.id()).stream().max(Comparator.comparingLong(Interview::id))
                        .map(Interview::skillScores).orElse(List.of()))
                .toList());
        if (expired > 0 && (weak.isEmpty() || expired >= weak.get().count())) {
            return new Reason(expired + (expired == 1 ? " invite" : " invites") + " expired before the candidate opened it.",
                    "Send fresh invites: ask the agent, which proposes them for your approval.", FixKind.REINVITE, null);
        }
        return weak.map(w -> new Reason(w.count() + " of " + w.of() + " rejected here scored below 3 on \"" + w.what() + "\".",
                        "Check that screening looks for evidence of \"" + w.what() + "\", so fewer reach the interview without it.",
                        FixKind.REVIEW_ROUND, null))
                .orElseGet(this::noCommonReason);
    }

    private Reason humanRound(Stage round, List<Candidate> rejected) {
        long noHire = rejected.stream().filter(c -> feedback.findByCandidate(c.id()).stream()
                .anyMatch(f -> f.forStage() == round && f.verdict() == HireVerdict.NO_HIRE)).count();
        if (noHire == 0) {
            return noCommonReason();
        }
        return new Reason(noHire + " of " + rejected.size() + " rejected here got a \"Do not hire\" verdict.",
                "Read the interviewers' notes on their pages: if they point to one gap, check that screening looks for it.",
                FixKind.REVIEW_ROUND, null);
    }

    private Reason noCommonReason() {
        return new Reason("No single reason stands out in the saved data.",
                "Get more people into the funnel: share the job link for more applicants.", FixKind.MORE_APPLICANTS, null);
    }
}
