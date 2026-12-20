package com.hireline.app.llm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.usage.UsageMeter;
import com.hireline.core.usage.LlmUsage;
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

    private final LlmClient llm;
    private final LlmCache cache;
    private final ObjectMapper json;
    private final UsageMeter usage;

    /** Tried in order: the main provider, then the fallback if one is configured. */
    private final List<LlmClient> providers;

    @org.springframework.beans.factory.annotation.Autowired
    public StructuredLlmCall(LlmClient llm, LlmCache cache, ObjectMapper json, UsageMeter usage,
                             Optional<FallbackLlm> fallback) {
        this.llm = llm;
        this.cache = cache;
        this.json = json;
        this.usage = usage;
        this.providers = fallback.map(f -> List.of(llm, f.client())).orElse(List.of(llm));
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
        List<String> failures = new ArrayList<>();
        for (LlmClient provider : providers) {
            if (provider != llm) {
                log.warn("AI call '{}' failed on {}; trying the fallback provider ({})",
                        request.promptName(), llm.model(), provider.model());
            }
            Optional<Result<T>> result = callOne(provider, request, reader, useCache, failures);
            if (result.isPresent()) {
                return result.get();
            }
        }
        throw new LlmCallFailedException(request.promptName(), failures);
    }

    /**
     * One provider: its cached answer, else up to {@link #MAX_ATTEMPTS} calls. Empty if every attempt failed (the
     * reasons are added to {@code failures}). The cache key holds the provider's model, so an answer is never
     * credited to a model that did not write it, and the main provider is asked again next time.
     */
    private <T> Optional<Result<T>> callOne(LlmClient provider, LlmRequest request, OutputReader<T> reader,
                                            boolean useCache, List<String> failures) {
        String key = cacheKey(request, provider.model());

        Optional<LlmResponse> cached = useCache ? cache.find(key) : Optional.empty();
        if (cached.isPresent()) {
            try {
                Result<T> result = read(cached.get(), reader);
                usage.record(request, cached.get(), LlmUsage.Outcome.CACHE_HIT); // what it saved
                return Optional.of(result);
            } catch (JsonProcessingException | InvalidLlmOutputException e) {
                // Validation rules got stricter since it was cached: ask again and replace it.
                log.warn("Cached answer for '{}' no longer valid, calling the AI again: {}",
                        request.promptName(), e.getMessage());
            }
        }

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                LlmResponse response = provider.complete(request);
                Result<T> result;
                try {
                    result = read(response, reader);
                } catch (JsonProcessingException | InvalidLlmOutputException e) {
                    usage.record(request, response, LlmUsage.Outcome.INVALID); // paid for, then refused
                    throw e;
                }
                usage.record(request, response, LlmUsage.Outcome.PAID); // under the model that answered
                if (useCache) {
                    saveToCache(key, request, response);
                }
                return Optional.of(result);
            } catch (LlmException | JsonProcessingException | InvalidLlmOutputException e) {
                if (e instanceof LlmException failed) { // billed but unusable (cut off, empty): still counted
                    failed.billed().ifPresent(billed -> usage.record(request, billed, LlmUsage.Outcome.INVALID));
                }
                log.warn("AI call '{}' attempt {} of {} on {} failed: {}",
                        request.promptName(), attempt, MAX_ATTEMPTS, provider.model(), e.getMessage());
                failures.add(provider.model() + ": " + e.getMessage());
            }
        }
        return Optional.empty();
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
