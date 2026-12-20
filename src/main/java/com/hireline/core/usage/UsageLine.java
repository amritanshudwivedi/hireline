package com.hireline.core.usage;

import java.math.BigDecimal;

/**
 * Usage summed over a group of AI calls (all, one feature, one model, one candidate).
 *
 * @param key       the group: a Feature name, a model id, a candidate id, or "all"
 * @param calls     calls made (answers used plus answers refused by the checks); not cache hits
 * @param refused   of those, answers the checks refused (paid for, then retried)
 * @param cacheHits answers served from the cache: no call, no cost
 * @param cost      dollars spent on the calls (priced ones only)
 * @param saved     dollars the cache hits would have cost
 * @param unpriced  calls to a model with no configured price, so not in cost
 */
public record UsageLine(String key, long calls, long refused, long cacheHits, long inputTokens, long outputTokens,
                        BigDecimal cost, BigDecimal saved, long unpriced) {
}
