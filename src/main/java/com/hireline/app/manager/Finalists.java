package com.hireline.app.manager;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.hireline.app.goal.RoundPlans;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.RoundFeedbackRepository;

/**
 * A goal's finalists (ManagerDecision.finalist), the only people the hiring manager's chat proposes a decision on,
 * and how many hires the goal still needs. Read fresh on each call: a move or new feedback changes it.
 */
@Service
public class Finalists {

    private final CandidateRepository candidates;
    private final RoleProfileRepository profiles;
    private final RoundPlans roundPlans;
    private final RoundFeedbackRepository feedback;
    private final GoalRepository goals;

    public Finalists(CandidateRepository candidates, RoleProfileRepository profiles, RoundPlans roundPlans,
                     RoundFeedbackRepository feedback, GoalRepository goals) {
        this.candidates = candidates;
        this.profiles = profiles;
        this.roundPlans = roundPlans;
        this.feedback = feedback;
        this.goals = goals;
    }

    /** @param hiresLeft the goal's target minus people hired, never below 0 */
    public record Pool(Set<Long> ids, int hiresLeft) {
        public boolean contains(long candidateId) {
            return ids.contains(candidateId);
        }
    }

    public Pool of(long goalId) {
        Set<Long> feedbackIn = feedback.feedbackInCurrentRound(goalId);
        Map<Integer, Integer> roundsByVersion = new HashMap<>();
        var all = candidates.findByGoal(goalId);
        Set<Long> ids = all.stream()
                .filter(c -> ManagerDecision.finalist(c.stage(), planRounds(c, roundsByVersion), feedbackIn.contains(c.id())))
                .map(Candidate::id)
                .collect(Collectors.toUnmodifiableSet());
        int target = goals.find(goalId).map(g -> g.targetHires()).orElse(0);
        long hired = all.stream().filter(c -> c.stage() == Stage.HIRED).count();
        return new Pool(ids, (int) Math.max(0, target - hired));
    }

    /** The size of the plan the candidate is pinned to (entering round 1 pins it); 0 before that. */
    private int planRounds(Candidate candidate, Map<Integer, Integer> roundsByVersion) {
        Integer version = candidate.roundPlanVersion();
        if (version == null) {
            return 0;
        }
        return roundsByVersion.computeIfAbsent(version, v -> profiles.find(candidate.goalId(), v)
                .map(p -> roundPlans.inUse(p).plan().size()).orElse(0));
    }
}
