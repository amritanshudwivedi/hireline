package com.hireline.core.usage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PriceAndFeatureTest {

    @Test
    void costIsTokensTimesThePricePerMillionInDollars() {
        Price price = new Price(new BigDecimal("0.27"), new BigDecimal("1.10"));
        // 2,000 in at $0.27/M + 500 out at $1.10/M = 0.00054 + 0.00055
        assertThat(price.cost(2_000, 500)).isEqualByComparingTo("0.001090");
        assertThat(price.cost(0, 0)).isEqualByComparingTo("0");
        assertThat(Price.FREE.cost(1_000_000, 1_000_000)).isEqualByComparingTo("0");
        assertThat(price.cost(1, 0).scale()).isEqualTo(6); // to a millionth of a dollar
        assertThatThrownBy(() -> new Price(new BigDecimal("-1"), BigDecimal.ONE)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyPromptFileHasAFeature() throws Exception {
        try (var files = java.nio.file.Files.list(java.nio.file.Path.of("src/main/resources/prompts"))) {
            files.map(p -> p.getFileName().toString().replaceAll("\\.v\\d+\\.md$", "")).distinct()
                    .forEach(name -> assertThat(Feature.of(name)).as(name).isNotEqualTo(Feature.OTHER));
        }
        assertThat(Feature.of("extract-resume-facts")).isEqualTo(Feature.SCREENING);
        assertThat(Feature.of("something-new")).isEqualTo(Feature.OTHER);
    }
}
