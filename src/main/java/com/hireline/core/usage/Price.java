package com.hireline.core.usage;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A model's price in US dollars per million tokens, in and out (configured, hireline.usage.prices).
 * Cost is worked out when the call is recorded, so a later price change does not rewrite history.
 */
public record Price(BigDecimal inputPerMillion, BigDecimal outputPerMillion) {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    public Price {
        if (inputPerMillion == null || outputPerMillion == null
                || inputPerMillion.signum() < 0 || outputPerMillion.signum() < 0) {
            throw new IllegalArgumentException("A price needs input and output per million tokens, zero or more");
        }
    }

    public static final Price FREE = new Price(BigDecimal.ZERO, BigDecimal.ZERO);

    /** In dollars, to 6 decimal places (a millionth of a dollar). */
    public BigDecimal cost(long inputTokens, long outputTokens) {
        return inputPerMillion.multiply(BigDecimal.valueOf(inputTokens))
                .add(outputPerMillion.multiply(BigDecimal.valueOf(outputTokens)))
                .divide(MILLION, 6, RoundingMode.HALF_UP);
    }
}
