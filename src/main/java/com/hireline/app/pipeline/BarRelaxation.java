package com.hireline.app.pipeline;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.hireline.app.interview.InterviewSpecs;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.pipeline.MustHaveRelaxation;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.resume.ResumeFact;

/**
 * "Lower the bar" suggestions for a goal that is short ({@link MustHaveRelaxation}). A use case with no web code,
 * shared by the dashboard and the Phase 7 agent. It only suggests: changing the profile is a new draft that a
 * recruiter approves (design rule 3).
 * <p>
 * The people it counts are those still at screening whose resume the AI has fully read: APPLIED, or rejected
 * from APPLIED or SCREENED (a recruiter would have to undo that reject). A half-read resume is left out, so a
 * must-have that is merely unknown never looks like a reason to lower the bar. Expected extra hires use the
 * forecast's pass rate from SCREENED to hire.
 */
@Service
public class BarRelaxation {

    private static final Set<Stage> SCREENING = Set.of(Stage.APPLIED, Stage.SCREENED);

    private final PipelineForecast pipeline;
    private final CandidateRepository candidates;
    private final ResumeFactRepository facts;
    private final StageEventRepository events;
    private final PipelineSettings settings;
    private final InterviewSpecs specs;

    public BarRelaxation(PipelineForecast pipeline, CandidateRepository candidates, ResumeFactRepository facts,
                         StageEventRepository events, PipelineSettings settings, InterviewSpecs specs) {
        this.specs = specs;
        this.pipeline = pipeline;
        this.candidates = candidates;
        this.facts = facts;
        this.events = events;
        this.settings = settings;
    }

    /**
     * @param addedPeople   more people who would meet the bar
     * @param fromRejected  of those, how many a recruiter rejected at screening
     * @param addedHires    addedPeople × the pass rate from SCREENED to hire
     */
    public record Suggestion(String criterion, int addedPeople, int fromRejected, double addedHires) {
    }

    /**
     * Most added first; empty when the goal has no forecast. Offered even when on track: the page decides.
     * A suggestion worth fewer than {@code min-suggestion-hires} expected hires is left out: it would not
     * change the forecast enough to be worth a profile change.
     */
    public List<Suggestion> suggest(long goalId) {
        return pipeline.forecast(goalId).map(forecast -> {
            List<Candidate> pool = candidates.findByGoal(goalId).stream().filter(this::atScreening).toList();
            List<List<ResumeFact>> poolFacts = pool.stream().map(c -> facts.findByCandidate(c.id())).toList();
            double rate = forecast.forecast().row(Stage.SCREENED).rateToHire();
            return MustHaveRelaxation.options(forecast.profile().criteria(), specs.forProfile(forecast.profile()),
                            poolFacts, settings.barScore()).stream()
                    .map(option -> new Suggestion(option.criterion(), option.who().size(),
                            (int) option.who().stream().filter(i -> pool.get(i).stage() == Stage.REJECTED).count(),
                            option.who().size() * rate))
                    .filter(suggestion -> suggestion.addedHires() >= settings.minSuggestionHires())
                    .toList();
        }).orElse(List.of());
    }

    private boolean atScreening(Candidate candidate) {
        if (candidate.aiFactsStatus() != AiFactsStatus.DONE) {
            return false;
        }
        if (candidate.stage() == Stage.APPLIED) {
            return true;
        }
        return candidate.stage() == Stage.REJECTED
                && events.rejectedFrom(candidate.id()).filter(SCREENING::contains).isPresent();
    }
}
