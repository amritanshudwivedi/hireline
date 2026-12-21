package com.hireline.app.llm;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.hireline.app.InvalidInputException;
import com.hireline.core.llm.ProviderChoice;
import com.hireline.core.llm.ProviderChoice.Slot;
import com.hireline.core.port.FallbackLlm;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.ProviderChoiceStore;

/**
 * The configured AI providers and the in-app choice of their order. The environment decides which providers exist
 * (LLM_*, and LLM_FALLBACK_* only behind a real main provider, rule 9: so with the fake AI there is only one, and the
 * fake AI is never a fallback); the Settings page only picks which one answers first and whether the other backs it
 * up. Read on every AI call, so a change applies from the next call, with no restart.
 */
@Component
public class AiProviders {

    private static final Logger log = LoggerFactory.getLogger(AiProviders.class);

    private final Map<Slot, LlmClient> clients = new EnumMap<>(Slot.class);
    private final ProviderChoiceStore store;

    public AiProviders(LlmClient llm, Optional<FallbackLlm> fallback, ProviderChoiceStore store) {
        clients.put(Slot.LLM, llm);
        fallback.ifPresent(f -> clients.put(Slot.LLM_FALLBACK, f.client()));
        this.store = store;
    }

    /** What one AI call uses: the providers to ask, in order, and every configured one for the cache lookup. */
    public record Plan(List<LlmClient> ask, List<LlmClient> lookUp) {
    }

    public Plan plan() {
        List<LlmClient> ask = current().order().stream().map(clients::get).toList();
        // Any configured provider's cached answer is reused, the chosen ones first, so the same input never pays
        // twice (rule 8), even for a provider the setting no longer asks.
        List<LlmClient> lookUp = new ArrayList<>(ask);
        clients.values().stream().filter(c -> !lookUp.contains(c)).forEach(lookUp::add);
        return new Plan(ask, List.copyOf(lookUp));
    }

    /** The choice in force: the saved one while it fits the configured providers, else the environment's order. */
    public ProviderChoice current() {
        Optional<ProviderChoice> saved;
        try {
            saved = store.find();
        } catch (RuntimeException e) {
            // The setting must never stop an AI call: without it, the environment's order applies.
            log.warn("Could not read the AI provider setting; using the order from the environment: {}", e.getMessage());
            saved = Optional.empty();
        }
        return ProviderChoice.effective(saved, configured());
    }

    public Set<Slot> configured() {
        return clients.keySet();
    }

    /** The model a configured provider calls, e.g. deepseek-flash. */
    public Optional<String> model(Slot slot) {
        return Optional.ofNullable(clients.get(slot)).map(LlmClient::model);
    }

    /** Saves a new order; the next AI call uses it. */
    public void choose(Slot main, Slot fallback) {
        if (main == null) {
            throw new InvalidInputException("Choose the main AI.");
        }
        if (main == fallback) {
            throw new InvalidInputException("The fallback must be another provider than the main one.");
        }
        ProviderChoice choice = new ProviderChoice(main, fallback);
        if (!choice.fits(configured())) {
            throw new InvalidInputException("That provider is not set up. Add its key and model in .env, then restart.");
        }
        store.save(choice);
        log.info("AI provider setting changed: main {}, fallback {}", model(main).orElseThrow(),
                fallback == null ? "none" : model(fallback).orElseThrow());
    }
}
