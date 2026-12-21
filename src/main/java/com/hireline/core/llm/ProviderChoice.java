package com.hireline.core.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Which configured AI provider answers first, and which one, if any, is asked when it fails (the in-app AI setting).
 * The providers themselves, with their keys, come from the environment; this only orders them, so a key never
 * reaches the database or a page.
 *
 * @param main     asked first on every call
 * @param fallback asked when the main one fails after its retry; null for none
 */
public record ProviderChoice(Slot main, Slot fallback) {

    /** A provider as configured in the environment: by LLM_* or by LLM_FALLBACK_*. */
    public enum Slot { LLM, LLM_FALLBACK }

    public ProviderChoice {
        Objects.requireNonNull(main, "main");
        if (main == fallback) {
            throw new IllegalArgumentException("The fallback must be another provider than the main one.");
        }
    }

    /** With nothing saved: as before the setting, LLM first, then LLM_FALLBACK when it is configured. */
    public static ProviderChoice defaultFor(Set<Slot> configured) {
        return new ProviderChoice(Slot.LLM, configured.contains(Slot.LLM_FALLBACK) ? Slot.LLM_FALLBACK : null);
    }

    /** True when every provider it names is configured now (the environment may have changed since it was saved). */
    public boolean fits(Set<Slot> configured) {
        return configured.contains(main) && (fallback == null || configured.contains(fallback));
    }

    /** The saved choice if it still fits the configured providers, else the default. */
    public static ProviderChoice effective(Optional<ProviderChoice> saved, Set<Slot> configured) {
        return saved.filter(c -> c.fits(configured)).orElseGet(() -> defaultFor(configured));
    }

    /** The providers to ask, in order. */
    public List<Slot> order() {
        List<Slot> order = new ArrayList<>(List.of(main));
        if (fallback != null) {
            order.add(fallback);
        }
        return List.copyOf(order);
    }
}
