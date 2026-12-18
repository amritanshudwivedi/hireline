package com.hireline.app.pipeline;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import com.hireline.app.goal.RoundPlans;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.pipeline.Funnel;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundPlan;

/**
 * Hires against the goal, and whether today's pipeline is enough to reach it (the gap math in {@link Funnel}).
 * A use case with no web code: the dashboard uses it, and so will the Phase 7 agent, so both always agree.
 * The funnel follows the round plan of the goal's latest approved profile; a candidate pinned to another
 * plan is read through it (see {@link Funnel}).
 */
@Service
@EnableConfigurationProperties(PipelineSettings.class)
public class PipelineForecast {

    private final GoalRepository goals;
    private final RoleProfileRepository profiles;
    private final CandidateRepository candidates;
    private final StageEventRepository events;
    private final RoundPlans roundPlans;
    private final PipelineSettings settings;

    public PipelineForecast(GoalRepository goals, RoleProfileRepository profiles, CandidateRepository candidates,
                            StageEventRepository events, RoundPlans roundPlans, PipelineSettings settings) {
        this.goals = goals;
        this.profiles = profiles;
        this.candidates = candidates;
        this.events = events;
        this.roundPlans = roundPlans;
        this.settings = settings;
    }

    public record GoalForecast(HiringGoal goal, RoleProfile profile, RoundPlan plan, Funnel.Forecast forecast) {

        public String label(Stage stage) {
            return plan.label(stage);
        }
    }

    /** Empty until the goal has a target and an approved profile: before that there is no bar and no plan. */
    public Optional<GoalForecast> forecast(long goalId) {
        Optional<HiringGoal> goal = goals.find(goalId).filter(g -> g.targetHires() != null);
        Optional<RoleProfile> profile = profiles.findLatestApproved(goalId);
        if (goal.isEmpty() || profile.isEmpty()) {
            return Optional.empty();
        }
        RoundPlan plan = roundPlans.inUse(profile.get()).plan();
        Map<Integer, Integer> roundsByVersion = new HashMap<>();
        List<Funnel.Path> paths = candidates.findByGoal(goalId).stream()
                .map(c -> path(c, ownRounds(c, roundsByVersion)))
                .toList();
        Funnel.Forecast forecast = Funnel.forecast(goal.get().targetHires(), plan.size(), paths,
                settings.assumedPassRates(), settings.minDecisions());
        return Optional.of(new GoalForecast(goal.get(), profile.get(), plan, forecast));
    }

    private Funnel.Path path(Candidate candidate, int ownRounds) {
        return new Funnel.Path(candidate.stage(), events.findByCandidate(candidate.id()).stream()
                .map(logged -> new Funnel.Move(logged.event().from(), logged.event().to()))
                .toList(), ownRounds);
    }

    /** The size of the round plan the candidate is pinned to (entering round 1 pins it); 0 if not pinned yet. */
    private int ownRounds(Candidate candidate, Map<Integer, Integer> roundsByVersion) {
        Integer version = candidate.roundPlanVersion();
        if (version == null) {
            return 0;
        }
        return roundsByVersion.computeIfAbsent(version, v -> profiles.find(candidate.goalId(), v)
                .map(p -> roundPlans.inUse(p).plan().size()).orElse(0));
    }
}
