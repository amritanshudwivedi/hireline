package com.hireline.app.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.usage.UsageMeter;
import com.hireline.app.usage.UsageSettings;
import com.hireline.core.port.FallbackLlm;
import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import com.hireline.core.port.LlmUsageLog;
import com.hireline.core.usage.LlmUsage;
import com.hireline.core.usage.UsageLine;

/** When the main provider fails after its retry, the same call goes to the fallback, recorded under its own model. */
class FallbackTest {

    private static final StructuredLlmCall.OutputReader<String> READER = json -> {
        if (!json.path("ok").asBoolean()) {
            throw new InvalidLlmOutputException("missing ok");
        }
        return "accepted";
    };

    private static final String DOWN = "down";

    /** Each queued answer is JSON text, or DOWN: the provider is unreachable. */
    static final class Provider implements LlmClient {
        final String model;
        final Deque<String> answers = new ArrayDeque<>();
        int calls;

        Provider(String model) {
            this.model = model;
        }

        @Override
        public String model() {
            return model;
        }

        @Override
        public LlmResponse complete(LlmRequest request) {
            calls++;
            String answer = answers.isEmpty() ? DOWN : answers.removeFirst();
            if (DOWN.equals(answer)) {
                throw LlmException.unreachable("AI provider unreachable or timed out", null);
            }
            return new LlmResponse(answer, model + "-0101", request.promptVersion(), 100, 20);
        }
    }

    private final Provider deepseek = new Provider("deepseek-flash");
    private final Provider openai = new Provider("openai-model");
    private final List<LlmUsage> recorded = new ArrayList<>();
    private final Map<String, LlmResponse> cached = new HashMap<>();

    private final LlmCache cache = new LlmCache() {
        @Override
        public Optional<LlmResponse> find(String key) {
            return Optional.ofNullable(cached.get(key));
        }

        @Override
        public void save(String key, String promptName, LlmResponse response) {
            cached.put(key, response);
        }
    };

    private final UsageMeter meter = new UsageMeter(new LlmUsageLog() {
        @Override
        public void record(LlmUsage usage) {
            recorded.add(usage);
        }

        @Override
        public List<UsageLine> summary(Group group, int limit) {
            return List.of();
        }
    }, new UsageSettings(Map.of()));

    private final StructuredLlmCall call = new StructuredLlmCall(deepseek, cache, new ObjectMapper(), meter,
            Optional.of(new FallbackLlm(openai)));
    private final LlmRequest request = new LlmRequest("extract-resume-facts", "v1", "system", "resume").about(7);

    @Test
    void aProviderThatIsDownHandsTheCallToTheFallbackAtOnceWithoutWaitingThroughARetry() {
        deepseek.answers.add(DOWN);
        openai.answers.add("{\"ok\": true}");

        var result = call.call(request, READER);

        assertThat(result.value()).isEqualTo("accepted");
        assertThat(result.model()).isEqualTo("openai-model-0101"); // saved with the result: who really answered
        assertThat(deepseek.calls).isEqualTo(1); // found in review: a second timeout only delays the fallback
        assertThat(recorded).singleElement().satisfies(u -> { // nothing billed by the failed calls
            assertThat(u.model()).isEqualTo("openai-model-0101");
            assertThat(u.outcome()).isEqualTo(LlmUsage.Outcome.PAID);
            assertThat(u.candidateId()).isEqualTo(7L);
        });
    }

    @Test
    void answersTheChecksRefuseTwiceAlsoGoToTheFallbackAndAreCounted() {
        deepseek.answers.add("{\"ok\": false}");
        deepseek.answers.add("{\"ok\": false}");
        openai.answers.add("{\"ok\": true}");

        call.call(request, READER);

        assertThat(recorded).extracting(LlmUsage::model, LlmUsage::outcome).containsExactly(
                org.assertj.core.groups.Tuple.tuple("deepseek-flash-0101", LlmUsage.Outcome.INVALID),
                org.assertj.core.groups.Tuple.tuple("deepseek-flash-0101", LlmUsage.Outcome.INVALID),
                org.assertj.core.groups.Tuple.tuple("openai-model-0101", LlmUsage.Outcome.PAID));
    }

    @Test
    void theMainProviderIsAskedFirstAndTheFallbackOnlyWhenItFails() {
        deepseek.answers.add("{\"ok\": true}");
        call.call(request, READER);
        assertThat(openai.calls).isZero();
    }

    /** Found in review: the same input must not pay the main provider again when the fallback's answer is cached. */
    @Test
    void aFallbackAnswerIsReusedFromTheCacheWithoutAskingTheMainProviderAgain() {
        deepseek.answers.add("{\"ok\": false}");
        deepseek.answers.add("{\"ok\": false}");
        openai.answers.add("{\"ok\": true}");
        call.call(request, READER);
        int paidToDeepseek = deepseek.calls;

        var again = call.call(request, READER);

        assertThat(again.model()).isEqualTo("openai-model-0101"); // cached under the model that wrote it
        assertThat(deepseek.calls).isEqualTo(paidToDeepseek);
        assertThat(recorded.get(recorded.size() - 1).outcome()).isEqualTo(LlmUsage.Outcome.CACHE_HIT);
    }

    @Test
    void whenBothFailTheCallFailsWithEveryReason() {
        assertThatThrownBy(() -> call.call(request, READER))
                .isInstanceOf(LlmCallFailedException.class)
                .hasMessageContaining("deepseek-flash: AI provider unreachable")
                .hasMessageContaining("openai-model: AI provider unreachable");
        assertThat(deepseek.calls).isEqualTo(1);
        assertThat(openai.calls).isEqualTo(2); // the last provider keeps its retry
    }

    @Test
    void withoutAFallbackNothingChanges() {
        var alone = new StructuredLlmCall(deepseek, cache, new ObjectMapper(), meter);
        assertThatThrownBy(() -> alone.call(request, READER)).isInstanceOf(LlmCallFailedException.class);
        assertThat(openai.calls).isZero();
    }
}
