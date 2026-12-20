package com.hireline.app.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;

@ExtendWith(OutputCaptureExtension.class)
class StructuredLlmCallTest {

    private static final LlmRequest REQUEST = new LlmRequest("test-prompt", "v3", "system", "input");

    /** Accepts {"ok": true} only. */
    private static final StructuredLlmCall.OutputReader<String> READER = json -> {
        if (!json.path("ok").asBoolean()) {
            throw new InvalidLlmOutputException("missing ok");
        }
        return "accepted";
    };

    private final Deque<Supplier<String>> answers = new ArrayDeque<>();
    private final InMemoryCache cache = new InMemoryCache();
    private int calls;

    private final LlmClient llm = new LlmClient() {
        @Override
        public String model() {
            return "test-model";
        }

        @Override
        public LlmResponse complete(LlmRequest request) {
            calls++;
            return new LlmResponse(answers.removeFirst().get(), "test-model", request.promptVersion());
        }
    };

    private final StructuredLlmCall call = new StructuredLlmCall(llm, cache, new ObjectMapper());

    /** One log line per answer, paid or from the cache; never what was asked or answered (resumes, names). */
    @Test
    void logsEachAnswerWithoutWhatWasAskedOrAnswered(CapturedOutput output) {
        LlmRequest personal = new LlmRequest("test-prompt", "v3", "system", "Resume of Priya Sharma, priya@example.com");
        answers.add(() -> "{\"ok\": true, \"note\": \"Priya closed 40 deals\"}");

        call.call(personal, READER);
        call.call(personal, READER); // the same input again: from the cache

        assertThat(output.getOut())
                .contains("AI Other (test-prompt v3): test-model, 0 in / 0 out tokens, no price, ")
                .contains("cache miss, main provider")
                .contains("cache hit, main provider")
                .doesNotContain("Priya").doesNotContain("example.com");
    }

    @Test
    void theLineSaysTheCostTheCheckAndTheProvider() {
        LlmResponse response = new LlmResponse("{}", "deepseek-flash", "v4", 1_000_000, 500_000);
        var price = Optional.of(new com.hireline.core.usage.Price(new java.math.BigDecimal("0.27"), new java.math.BigDecimal("1.10")));

        assertThat(StructuredLlmCall.line(new LlmRequest("extract-resume-facts", "v4", "s", "u"), response,
                com.hireline.core.usage.LlmUsage.Outcome.INVALID, 2140, "miss", true, price))
                .isEqualTo("AI Resume screening (extract-resume-facts v4): deepseek-flash, 1000000 in / 500000 out tokens,"
                        + " $0.820000, 2140ms, cache miss, fallback provider, refused by our checks");
        assertThat(StructuredLlmCall.line(new LlmRequest("extract-resume-facts", "v4", "s", "u"), response,
                com.hireline.core.usage.LlmUsage.Outcome.CACHE_HIT, 0, "hit", false, price))
                .contains("saved $0.820000, 0ms, cache hit, main provider");
    }

    @Test
    void returnsValueWithTraceInfo() {
        answers.add(() -> "{\"ok\": true}");

        var result = call.call(REQUEST, READER);

        assertThat(result.value()).isEqualTo("accepted");
        assertThat(result.model()).isEqualTo("test-model");
        assertThat(result.promptVersion()).isEqualTo("v3");
        assertThat(calls).isEqualTo(1);
    }

    @Test
    void stripsMarkdownCodeFence() {
        answers.add(() -> "```json\n{\"ok\": true}\n```");

        assertThat(call.call(REQUEST, READER).value()).isEqualTo("accepted");
    }

    @Test
    void retriesOnceAfterBadOutput() {
        answers.add(() -> "Sure! Here is your JSON:");
        answers.add(() -> "{\"ok\": true}");

        assertThat(call.call(REQUEST, READER).value()).isEqualTo("accepted");
        assertThat(calls).isEqualTo(2);
    }

    @Test
    void retriesOnceAfterProviderError() {
        answers.add(() -> {
            throw new LlmException("timeout");
        });
        answers.add(() -> "{\"ok\": true}");

        assertThat(call.call(REQUEST, READER).value()).isEqualTo("accepted");
    }

    @Test
    void givesUpAfterTwoBadAttempts() {
        answers.addAll(List.of(() -> "{\"ok\": false}", () -> "{\"ok\": false}", () -> "{\"ok\": true}"));

        assertThatThrownBy(() -> call.call(REQUEST, READER))
                .isInstanceOf(LlmCallFailedException.class)
                .hasMessageContaining("test-prompt")
                .hasMessageContaining("missing ok");
        assertThat(calls).isEqualTo(2);
        assertThat(cache.entries).isEmpty();
    }

    @Test
    void sameInputIsAnsweredFromCacheWithoutCallingTheAi() {
        answers.add(() -> "{\"ok\": true}");

        var first = call.call(REQUEST, READER);
        var second = call.call(REQUEST, READER);

        assertThat(calls).isEqualTo(1);
        assertThat(second).isEqualTo(first);
    }

    @Test
    void onlyValidAnswersAreCached() {
        answers.add(() -> "{\"ok\": false}");
        answers.add(() -> "{\"ok\": true}");

        call.call(REQUEST, READER);

        assertThat(cache.entries.values()).extracting(LlmResponse::rawJson).containsExactly("{\"ok\": true}");
    }

    @Test
    void newPromptVersionOrInputMissesTheCache() {
        answers.addAll(List.of(() -> "{\"ok\": true}", () -> "{\"ok\": true}", () -> "{\"ok\": true}"));

        call.call(REQUEST, READER);
        call.call(new LlmRequest("test-prompt", "v4", "system", "input"), READER);
        call.call(new LlmRequest("test-prompt", "v3", "system", "other input"), READER);

        assertThat(calls).isEqualTo(3);
    }

    @Test
    void cachedAnswerThatNoLongerValidatesIsReplaced() {
        cache.entries.put(StructuredLlmCall.cacheKey(REQUEST, "test-model"),
                new LlmResponse("{\"ok\": false}", "test-model", "v3"));
        answers.add(() -> "{\"ok\": true}");

        assertThat(call.call(REQUEST, READER).value()).isEqualTo("accepted");
        assertThat(calls).isEqualTo(1);
        assertThat(cache.entries.values()).extracting(LlmResponse::rawJson).containsExactly("{\"ok\": true}");
    }

    @Test
    void failedCacheWriteStillReturnsTheAnswer() {
        var brokenCache = new InMemoryCache() {
            @Override
            public void save(String key, String promptName, LlmResponse response) {
                throw new IllegalStateException("database down");
            }
        };
        answers.add(() -> "{\"ok\": true}");

        var result = new StructuredLlmCall(llm, brokenCache, new ObjectMapper()).call(REQUEST, READER);

        assertThat(result.value()).isEqualTo("accepted");
    }

    private static class InMemoryCache implements LlmCache {
        final Map<String, LlmResponse> entries = new HashMap<>();

        @Override
        public Optional<LlmResponse> find(String key) {
            return Optional.ofNullable(entries.get(key));
        }

        @Override
        public void save(String key, String promptName, LlmResponse response) {
            entries.put(key, response);
        }
    }
}
