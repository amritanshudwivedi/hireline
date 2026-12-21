package com.hireline.app.llm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.usage.UsageMeter;
import com.hireline.core.usage.Feature;
import com.hireline.core.usage.LlmUsage;
import com.hireline.core.usage.Price;
import com.hireline.core.port.FallbackLlm;
import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;

/**
 * Calls the LLM and turns its answer into a checked Java value:
 * <ol>
 *   <li>Cache: a validated answer for the same input is reused, not paid for again (design rule 8).</li>
 *   <li>Call → strip code fence → parse JSON → reader normalizes and validates (design rule 6).</li>
 *   <li>On any failure retry once, then give up.</li>
 *   <li>Only answers that passed validation are cached, so a bad answer is never replayed.</li>
 * </ol>
 * Shared by every AI step (role profile, resume facts, interview scoring).
 */
@Component
public class StructuredLlmCall {

    /** First try plus one retry. */
    static final int MAX_ATTEMPTS = 2;

    private static final Logger log = LoggerFactory.getLogger(StructuredLlmCall.class);

    /** One line per AI answer (see {@link #line}): a logger of its own, so it can be filtered or turned off. */
    private static final Logger calls = LoggerFactory.getLogger("hireline.ai");

    private final LlmCache cache;
    private final ObjectMapper json;
    private final UsageMeter usage;

    /** The providers for one call, read when it starts: the in-app setting applies from the next call (AiProviders). */
    private final Supplier<AiProviders.Plan> providers;

    @org.springframework.beans.factory.annotation.Autowired
    public StructuredLlmCall(AiProviders providers, LlmCache cache, ObjectMapper json, UsageMeter usage) {
        this.cache = cache;
        this.json = json;
        this.usage = usage;
        this.providers = providers::plan;
    }

    /** A fixed order, the main provider then the fallback if given: for tests that build one by hand. */
    public StructuredLlmCall(LlmClient llm, LlmCache cache, ObjectMapper json, UsageMeter usage,
                             Optional<FallbackLlm> fallback) {
        this.cache = cache;
        this.json = json;
        this.usage = usage;
        List<LlmClient> fixed = fallback.map(f -> List.of(llm, f.client())).orElse(List.of(llm));
        this.providers = () -> new AiProviders.Plan(fixed, fixed);
    }

    public StructuredLlmCall(LlmClient llm, LlmCache cache, ObjectMapper json, UsageMeter usage) {
        this(llm, cache, json, usage, Optional.empty());
    }

    /** Without usage records: for tests that build one by hand. */
    public StructuredLlmCall(LlmClient llm, LlmCache cache, ObjectMapper json) {
        this(llm, cache, json, UsageMeter.NONE);
    }

    /** Turns parsed JSON into T, or throws {@link InvalidLlmOutputException}. */
    @FunctionalInterface
    public interface OutputReader<T> {
        T read(JsonNode output);
    }

    /** The checked value plus where it came from, to save alongside it (design rule 7). */
    public record Result<T>(T value, String model, String promptVersion) {
    }

    /** @throws LlmCallFailedException if every attempt failed */
    public <T> Result<T> call(LlmRequest request, OutputReader<T> reader) {
        return call(request, reader, true);
    }

    /**
     * Without the cache: for a step whose right answer depends on live data the input does not hold (the pipeline
     * agent's first step sees no data yet, so a cached answer would be replayed for every goal and every day).
     * Still validated and retried once.
     */
    public <T> Result<T> callUncached(LlmRequest request, OutputReader<T> reader) {
        return call(request, reader, false);
    }

    private <T> Result<T> call(LlmRequest request, OutputReader<T> reader, boolean useCache) {
        // Any provider's cached answer first (main first), so the same input never pays twice (rule 8): an answer
        // the fallback gave in an outage is reused without asking the main provider again.
        AiProviders.Plan plan = providers.get();
        List<LlmClient> ask = plan.ask();
        if (useCache) {
            for (LlmClient provider : plan.lookUp()) {
                Optional<Result<T>> cached = cached(cacheKey(request, provider.model()), request, reader);
                if (cached.isPresent()) {
                    return cached.get();
                }
            }
        }
        List<String> failures = new ArrayList<>();
        for (int i = 0; i < ask.size(); i++) {
            LlmClient provider = ask.get(i);
            if (i > 0) {
                log.warn("AI call '{}' failed on {}; trying the fallback provider ({})",
                        request.promptName(), ask.getFirst().model(), provider.model());
            }
            boolean another = i < ask.size() - 1;
            Optional<Result<T>> result = callProvider(provider, another, i > 0, request, reader, useCache, failures);
            if (result.isPresent()) {
                return result.get();
            }
        }
        throw new LlmCallFailedException(request.promptName(), failures);
    }

    private <T> Optional<Result<T>> cached(String key, LlmRequest request, OutputReader<T> reader) {
        Optional<LlmResponse> cached = cache.find(key);
        if (cached.isEmpty()) {
            return Optional.empty();
        }
        try {
            Result<T> result = read(cached.get(), reader);
            usage.record(request, cached.get(), LlmUsage.Outcome.CACHE_HIT); // what it saved
            logCall(request, cached.get(), LlmUsage.Outcome.CACHE_HIT, 0, "hit", false);
            return Optional.of(result);
        } catch (JsonProcessingException | InvalidLlmOutputException e) {
            // Validation rules got stricter since it was cached: ask again and replace it.
            log.warn("Cached answer for '{}' no longer valid, calling the AI again: {}",
                    request.promptName(), e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Up to {@link #MAX_ATTEMPTS} calls to one provider. Empty if they all failed (the reasons are added to
     * {@code failures}). When the provider is unreachable or timed out and {@code another} provider follows, it is
     * not retried: the next one is tried at once. The cache key holds this provider's model, so an answer is never
     * credited to a model that did not write it.
     */
    private <T> Optional<Result<T>> callProvider(LlmClient provider, boolean another, boolean fallback,
                                                 LlmRequest request, OutputReader<T> reader, boolean useCache,
                                                 List<String> failures) {
        String cacheState = useCache ? "miss" : "off";
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            long start = System.nanoTime();
            try {
                LlmResponse response = provider.complete(request);
                long ms = (System.nanoTime() - start) / 1_000_000;
                Result<T> result;
                try {
                    result = read(response, reader);
                } catch (JsonProcessingException | InvalidLlmOutputException e) {
                    usage.record(request, response, LlmUsage.Outcome.INVALID); // paid for, then refused
                    logCall(request, response, LlmUsage.Outcome.INVALID, ms, cacheState, fallback);
                    throw e;
                }
                usage.record(request, response, LlmUsage.Outcome.PAID); // under the model that answered
                logCall(request, response, LlmUsage.Outcome.PAID, ms, cacheState, fallback);
                if (useCache) {
                    saveToCache(cacheKey(request, provider.model()), request, response);
                }
                return Optional.of(result);
            } catch (LlmException | JsonProcessingException | InvalidLlmOutputException e) {
                if (e instanceof LlmException failed) { // billed but unusable (cut off, empty): still counted
                    long ms = (System.nanoTime() - start) / 1_000_000;
                    failed.billed().ifPresent(billed -> {
                        usage.record(request, billed, LlmUsage.Outcome.INVALID);
                        logCall(request, billed, LlmUsage.Outcome.INVALID, ms, cacheState, fallback);
                    });
                }
                log.warn("AI call '{}' attempt {} of {} on {} failed: {}",
                        request.promptName(), attempt, MAX_ATTEMPTS, provider.model(), e.getMessage());
                failures.add(provider.model() + ": " + e.getMessage());
                if (another && e instanceof LlmException failed && failed.isUnreachable()) {
                    break; // an outage: waiting through another timeout would only delay the fallback
                }
            }
        }
        return Optional.empty();
    }

    private void logCall(LlmRequest request, LlmResponse response, LlmUsage.Outcome outcome, long ms, String cache,
                         boolean fallback) {
        if (calls.isInfoEnabled()) {
            calls.info(line(request, response, outcome, ms, cache, fallback, usage.priceOf(response.model())));
        }
    }

    /**
     * e.g. {@code AI Resume screening (extract-resume-facts v4): deepseek-flash, 1820 in / 310 out tokens, $0.000412,
     * 2140ms, cache miss, main provider}. What was asked and answered is never logged: it holds resumes, names and
     * candidates' own words. A cache hit's tokens and cost are what it saved.
     */
    static String line(LlmRequest request, LlmResponse response, LlmUsage.Outcome outcome, long ms, String cache,
                       boolean fallback, Optional<Price> price) {
        String cost = price.map(p -> "$" + p.cost(response.inputTokens(), response.outputTokens()).toPlainString())
                .orElse("no price");
        return "AI " + Feature.of(request.promptName()).label() + " (" + request.promptName() + " "
                + request.promptVersion() + "): " + response.model() + ", " + response.inputTokens() + " in / "
                + response.outputTokens() + " out tokens, " + (outcome == LlmUsage.Outcome.CACHE_HIT ? "saved " : "")
                + cost + ", " + ms + "ms, cache " + cache + ", " + (fallback ? "fallback" : "main") + " provider"
                + (outcome == LlmUsage.Outcome.INVALID ? ", refused by our checks" : "");
    }

    private <T> Result<T> read(LlmResponse response, OutputReader<T> reader) throws JsonProcessingException {
        JsonNode output = json.readTree(stripCodeFence(response.rawJson()));
        return new Result<>(reader.read(output), response.model(), response.promptVersion());
    }

    /** A paid, valid answer is still returned if the cache write fails. */
    private void saveToCache(String key, LlmRequest request, LlmResponse response) {
        try {
            cache.save(key, request.promptName(), response);
        } catch (RuntimeException e) {
            log.warn("Could not cache AI answer for '{}': {}", request.promptName(), e.getMessage());
        }
    }

    /**
     * Same prompt (name, version and text), same model, same input → same key.
     * Prompt text is included so an edit without a version bump cannot serve stale answers.
     * Model is included so a cached answer is never credited to a model that did not produce it.
     */
    static String cacheKey(LlmRequest request, String model) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            for (String part : List.of(request.promptName(), request.promptVersion(), model,
                    request.systemPrompt(), request.userContent())) {
                sha256.update(part.getBytes(StandardCharsets.UTF_8));
                sha256.update((byte) 0); // separator, so ("ab","c") and ("a","bc") differ
            }
            return HexFormat.of().formatHex(sha256.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    /** Models often wrap JSON in ```json ... ``` despite being told not to. */
    static String stripCodeFence(String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            int closingFence = text.lastIndexOf("```");
            if (firstLineEnd > 0 && closingFence > firstLineEnd) {
                return text.substring(firstLineEnd + 1, closingFence).strip();
            }
        }
        return text;
    }
}
