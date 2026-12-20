package com.hireline.app.usage;

import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import com.hireline.core.port.LlmUsageLog;
import com.hireline.core.usage.Feature;
import com.hireline.core.usage.LlmUsage;
import com.hireline.core.usage.Price;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Records each AI call's tokens and cost (StructuredLlmCall calls it for every answer, paid or from the cache).
 * Never in the way: a failed write is logged and the AI answer is still used.
 */
@Service
@EnableConfigurationProperties(UsageSettings.class)
public class UsageMeter {

    /** For code that builds a StructuredLlmCall by hand (tests): records nothing. */
    public static final UsageMeter NONE = new UsageMeter(new LlmUsageLog() {
        @Override
        public void record(LlmUsage usage) {
        }

        @Override
        public java.util.List<com.hireline.core.usage.UsageLine> summary(Group group, int limit) {
            return java.util.List.of();
        }
    }, new UsageSettings(Map.of()));

    private static final Logger log = LoggerFactory.getLogger(UsageMeter.class);

    private final LlmUsageLog usageLog;
    private final Map<String, Price> prices;

    public UsageMeter(LlmUsageLog usageLog, UsageSettings settings) {
        this.usageLog = usageLog;
        this.prices = settings.prices().entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                e -> new Price(e.getValue().inputPerMillion(), e.getValue().outputPerMillion())));
    }

    /**
     * The model's price; a provider may report a dated id ("deepseek-flash-1214" for "deepseek-flash"), so the
     * longest configured id it starts with counts too.
     */
    public Optional<Price> priceOf(String model) {
        if (model == null) {
            return Optional.empty();
        }
        Price exact = prices.get(model);
        if (exact != null) {
            return Optional.of(exact);
        }
        return prices.entrySet().stream().filter(e -> model.startsWith(e.getKey() + "-"))
                .max(java.util.Comparator.comparingInt(e -> e.getKey().length())).map(Map.Entry::getValue);
    }

    public Map<String, Price> prices() {
        return prices;
    }

    public void record(LlmRequest request, LlmResponse response, LlmUsage.Outcome outcome) {
        try {
            BigDecimal cost = priceOf(response.model())
                    .map(p -> p.cost(response.inputTokens(), response.outputTokens())).orElse(null);
            usageLog.record(new LlmUsage(request.promptName(), Feature.of(request.promptName()), response.model(),
                    outcome, request.candidateId(), request.goalId(), response.inputTokens(), response.outputTokens(),
                    cost));
        } catch (RuntimeException e) {
            log.warn("Could not record AI usage for '{}': {}", request.promptName(), e.getMessage());
        }
    }
}
