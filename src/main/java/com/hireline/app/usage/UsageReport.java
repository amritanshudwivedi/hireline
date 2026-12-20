package com.hireline.app.usage;

import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.LlmUsageLog;
import com.hireline.core.usage.Feature;
import com.hireline.core.usage.Price;
import com.hireline.core.usage.UsageLine;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.List;
import java.util.Map;

/** What the AI usage page shows: totals, by feature, by model, and the candidates who cost the most. */
@Service
public class UsageReport {

    static final int TOP_CANDIDATES = 20;
    static final int ALL_GOALS = 10_000;

    /** A line with a readable name: a feature's label, a model id, or a candidate's name. */
    public record Line(String name, Long candidateId, UsageLine usage) {
    }

    /** A configured price, for the page. */
    public record ModelPrice(String model, Price price) {
    }

    /**
     * What a goal's AI work cost, and per hire.
     *
     * @param perHire   spent ÷ hires so far; null with no hire yet
     * @param forTarget perHire × the target: what all the hires would cost at this rate (an estimate); null with no
     *                  hire yet or no target
     */
    public record GoalCost(long goalId, String name, Integer target, long hired, UsageLine usage, BigDecimal perHire,
                           BigDecimal forTarget) {
    }

    public record Report(UsageLine total, List<Line> byFeature, List<Line> byModel, List<Line> topCandidates,
                         List<ModelPrice> prices, List<GoalCost> byGoal) {

        public boolean empty() {
            return total.calls() == 0 && total.cacheHits() == 0;
        }
    }

    private final LlmUsageLog usage;
    private final CandidateRepository candidates;
    private final UsageMeter meter;
    private final GoalRepository goals;

    UsageReport(LlmUsageLog usage, CandidateRepository candidates, UsageMeter meter, GoalRepository goals) {
        this.usage = usage;
        this.candidates = candidates;
        this.meter = meter;
        this.goals = goals;
    }

    public Report report() {
        UsageLine total = usage.summary(LlmUsageLog.Group.ALL, 1).stream().findFirst()
                .orElse(new UsageLine("all", 0, 0, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0));
        List<Line> byFeature = usage.summary(LlmUsageLog.Group.FEATURE, 50).stream()
                .map(l -> new Line(Feature.valueOf(l.key()).label(), null, l)).toList();
        List<Line> byModel = usage.summary(LlmUsageLog.Group.MODEL, 50).stream()
                .map(l -> new Line(l.key(), null, l)).toList();
        List<Line> topCandidates = usage.summary(LlmUsageLog.Group.CANDIDATE, TOP_CANDIDATES).stream()
                .map(l -> {
                    long id = Long.parseLong(l.key());
                    return new Line(candidates.find(id).map(Candidate::name).orElse("Candidate " + id), id, l);
                }).toList();
        List<ModelPrice> prices = meter.prices().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> new ModelPrice(e.getKey(), e.getValue())).toList();
        // Every goal, not a top N: found in review, a goal with no cost (the fake AI) fell off a capped list.
        List<GoalCost> byGoal = usage.summary(LlmUsageLog.Group.GOAL, ALL_GOALS).stream().map(this::goalCost).toList();
        return new Report(total, byFeature, byModel, topCandidates, prices, byGoal);
    }

    private GoalCost goalCost(UsageLine line) {
        long goalId = Long.parseLong(line.key());
        Optional<HiringGoal> goal = goals.find(goalId);
        String name = goal.map(HiringGoal::role).filter(r -> r != null && !r.isBlank()).orElse("Goal " + goalId);
        Integer target = goal.map(HiringGoal::targetHires).orElse(null);
        // As on the dashboard. A hire who deletes their data is erased with their history, so is no longer counted.
        long hired = candidates.findByGoal(goalId).stream().filter(c -> c.stage() == Stage.HIRED).count();
        BigDecimal perHire = hired == 0 ? null : line.cost().divide(BigDecimal.valueOf(hired), 6, RoundingMode.HALF_UP);
        BigDecimal forTarget = perHire == null || target == null ? null : perHire.multiply(BigDecimal.valueOf(target));
        return new GoalCost(goalId, name, target, hired, line, perHire, forTarget);
    }
}
