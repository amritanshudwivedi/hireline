package com.hireline.app.usage;

import com.hireline.core.candidate.Candidate;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.LlmUsageLog;
import com.hireline.core.usage.Feature;
import com.hireline.core.usage.Price;
import com.hireline.core.usage.UsageLine;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** What the AI usage page shows: totals, by feature, by model, and the candidates who cost the most. */
@Service
public class UsageReport {

    static final int TOP_CANDIDATES = 20;

    /** A line with a readable name: a feature's label, a model id, or a candidate's name. */
    public record Line(String name, Long candidateId, UsageLine usage) {
    }

    /** A configured price, for the page. */
    public record ModelPrice(String model, Price price) {
    }

    public record Report(UsageLine total, List<Line> byFeature, List<Line> byModel, List<Line> topCandidates,
                         List<ModelPrice> prices) {

        public boolean empty() {
            return total.calls() == 0 && total.cacheHits() == 0;
        }
    }

    private final LlmUsageLog usage;
    private final CandidateRepository candidates;
    private final UsageMeter meter;

    UsageReport(LlmUsageLog usage, CandidateRepository candidates, UsageMeter meter) {
        this.usage = usage;
        this.candidates = candidates;
        this.meter = meter;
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
        return new Report(total, byFeature, byModel, topCandidates, prices);
    }
}
