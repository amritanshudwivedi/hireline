package com.hireline.app.usage;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

/**
 * hireline.usage.prices: dollars per million tokens, per model id as the provider reports it. A model with no entry
 * is recorded without a cost, and the AI usage page says so.
 */
@ConfigurationProperties("hireline.usage")
public record UsageSettings(Map<String, ModelPrice> prices) {

    public record ModelPrice(BigDecimal inputPerMillion, BigDecimal outputPerMillion) {
    }

    public UsageSettings {
        prices = prices == null ? Map.of() : Map.copyOf(prices);
    }
}
