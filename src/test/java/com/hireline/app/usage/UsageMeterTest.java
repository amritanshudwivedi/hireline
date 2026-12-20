package com.hireline.app.usage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.app.llm.StructuredLlmCall;
import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import com.hireline.core.port.LlmUsageLog;
import com.hireline.core.usage.Feature;
import com.hireline.core.usage.LlmUsage;
import com.hireline.core.usage.UsageLine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Every AI answer is recorded once: paid, refused by the checks, or from the cache (what it saved). */
class UsageMeterTest {

    private static final StructuredLlmCall.OutputReader<String> READER = json -> {
        if (!json.path("ok").asBoolean()) {
            throw new InvalidLlmOutputException("missing ok");
        }
        return "accepted";
    };

    private final List<LlmUsage> recorded = new ArrayList<>();
    private final Deque<String> answers = new ArrayDeque<>();
    private final Map<String, LlmResponse> cached = new HashMap<>();

    private final LlmClient llm = new LlmClient() {
        @Override
        public String model() {
            return "priced-model";
        }

        @Override
        public LlmResponse complete(LlmRequest request) {
            return new LlmResponse(answers.removeFirst(), "priced-model", request.promptVersion(), 2_000, 500);
        }
    };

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
    }, new UsageSettings(Map.of("priced-model",
            new UsageSettings.ModelPrice(new BigDecimal("0.27"), new BigDecimal("1.10")))));

    private final StructuredLlmCall call = new StructuredLlmCall(llm, cache, new ObjectMapper(), meter);
    private final LlmRequest screening = new LlmRequest("extract-resume-facts", "v1", "system", "resume").about(42);

    @Test
    void aPaidCallIsRecordedWithItsFeatureCandidateTokensAndCost() {
        answers.add("{\"ok\": true}");
        call.call(screening, READER);

        assertThat(recorded).singleElement().satisfies(u -> {
            assertThat(u.outcome()).isEqualTo(LlmUsage.Outcome.PAID);
            assertThat(u.feature()).isEqualTo(Feature.SCREENING);
            assertThat(u.candidateId()).isEqualTo(42L);
            assertThat(u.model()).isEqualTo("priced-model");
            assertThat(u.inputTokens()).isEqualTo(2_000);
            assertThat(u.outputTokens()).isEqualTo(500);
            assertThat(u.cost()).isEqualByComparingTo("0.001090");
        });
    }

    @Test
    void theSameCallAgainIsACacheHitThatCountsWhatItSaved() {
        answers.add("{\"ok\": true}");
        call.call(screening, READER);
        call.call(screening, READER); // no answer queued: it must come from the cache

        assertThat(recorded).extracting(LlmUsage::outcome).containsExactly(LlmUsage.Outcome.PAID, LlmUsage.Outcome.CACHE_HIT);
        assertThat(recorded.get(1).cost()).isEqualByComparingTo("0.001090"); // saved
        assertThat(recorded.get(1).candidateId()).isEqualTo(42L);
    }

    @Test
    void anAnswerTheChecksRefuseIsStillPaidForAndCounted() {
        answers.add("{\"ok\": false}");
        answers.add("{\"ok\": true}");
        call.call(screening, READER);

        assertThat(recorded).extracting(LlmUsage::outcome).containsExactly(LlmUsage.Outcome.INVALID, LlmUsage.Outcome.PAID);
        assertThat(recorded).allSatisfy(u -> assertThat(u.cost()).isEqualByComparingTo("0.001090"));
    }

    /** Found in review: a reply cut off at max_tokens is billed in full, then retried; both must count. */
    @Test
    void aBilledReplyTheClientCouldNotUseIsCounted() {
        LlmClient cutOff = new LlmClient() {
            private int calls;

            @Override
            public String model() {
                return "priced-model";
            }

            @Override
            public LlmResponse complete(LlmRequest request) {
                if (calls++ == 0) {
                    throw new com.hireline.core.port.LlmException("AI answer was cut off at max_tokens=4000",
                            new LlmResponse("", "priced-model", request.promptVersion(), 2_000, 4_000));
                }
                return new LlmResponse("{\"ok\": true}", "priced-model", request.promptVersion(), 2_000, 500);
            }
        };
        new StructuredLlmCall(cutOff, cache, new ObjectMapper(), meter).call(screening, READER);

        assertThat(recorded).extracting(LlmUsage::outcome).containsExactly(LlmUsage.Outcome.INVALID, LlmUsage.Outcome.PAID);
        assertThat(recorded.get(0).outputTokens()).isEqualTo(4_000);
    }

    @Test
    void aDatedModelIdTheProviderReportsUsesItsModelsPrice() {
        assertThat(meter.priceOf("priced-model-1214")).isPresent();
        assertThat(meter.priceOf("priced-modelx")).isEmpty();
        assertThat(meter.priceOf("other")).isEmpty();
    }

    @Test
    void aModelWithNoPriceIsRecordedWithoutACost() {
        UsageMeter noPrices = new UsageMeter(new LlmUsageLog() {
            @Override
            public void record(LlmUsage usage) {
                recorded.add(usage);
            }

            @Override
            public List<UsageLine> summary(Group group, int limit) {
                return List.of();
            }
        }, new UsageSettings(Map.of()));
        answers.add("{\"ok\": true}");
        new StructuredLlmCall(llm, cache, new ObjectMapper(), noPrices).call(screening, READER);

        assertThat(recorded).singleElement().satisfies(u -> assertThat(u.cost()).isNull());
    }

    @Test
    void aFailedUsageWriteNeverBreaksTheCall() {
        UsageMeter broken = new UsageMeter(new LlmUsageLog() {
            @Override
            public void record(LlmUsage usage) {
                throw new IllegalStateException("database down");
            }

            @Override
            public List<UsageLine> summary(Group group, int limit) {
                return List.of();
            }
        }, new UsageSettings(Map.of()));
        answers.add("{\"ok\": true}");
        assertThat(new StructuredLlmCall(llm, cache, new ObjectMapper(), broken).call(screening, READER).value())
                .isEqualTo("accepted");
    }
}
