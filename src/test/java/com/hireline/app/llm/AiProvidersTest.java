package com.hireline.app.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.InvalidInputException;
import com.hireline.app.usage.UsageMeter;
import com.hireline.core.llm.ProviderChoice;
import com.hireline.core.llm.ProviderChoice.Slot;
import com.hireline.core.port.FallbackLlm;
import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import com.hireline.core.port.ProviderChoiceStore;

/** The in-app AI setting: it orders the configured providers, and every AI call reads it when it starts. */
class AiProvidersTest {

    private static final StructuredLlmCall.OutputReader<String> READER = json -> json.path("who").asText();

    private final FallbackTest.Provider deepseek = new FallbackTest.Provider("deepseek-flash");
    private final FallbackTest.Provider openai = new FallbackTest.Provider("openai-model");

    /** In memory; broken = the database cannot be read. */
    private final class Store implements ProviderChoiceStore {
        ProviderChoice saved;
        boolean broken;

        @Override
        public Optional<ProviderChoice> find() {
            if (broken) {
                throw new IllegalStateException("database down");
            }
            return Optional.ofNullable(saved);
        }

        @Override
        public void save(ProviderChoice choice) {
            saved = choice;
        }
    }

    private final Store store = new Store();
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

    private final AiProviders providers = new AiProviders(deepseek, Optional.of(new FallbackLlm(openai)), store);
    private final StructuredLlmCall call = new StructuredLlmCall(providers, cache, new ObjectMapper(), UsageMeter.NONE);
    private final LlmRequest request = new LlmRequest("extract-resume-facts", "v1", "system", "resume");

    @Test
    void withNothingSavedTheMainProviderAnswersAndTheOtherBacksItUpAsBefore() {
        assertThat(providers.plan().ask()).containsExactly(deepseek, openai);
        deepseek.answers.add("{\"who\": \"deepseek\"}");

        assertThat(call.call(request, READER).value()).isEqualTo("deepseek");
    }

    @Test
    void swappingThemAppliesFromTheNextCallWithNoRestart() {
        providers.choose(Slot.LLM_FALLBACK, Slot.LLM);
        openai.answers.add("{\"who\": \"openai\"}");

        var result = call.call(request, READER);

        assertThat(result.value()).isEqualTo("openai");
        assertThat(result.model()).isEqualTo("openai-model-0101"); // saved with the result: who really answered
        assertThat(deepseek.calls).isZero();
    }

    @Test
    void withNoFallbackAFailedCallIsNotHandedOnButAnyProvidersCachedAnswerIsStillReused() {
        providers.choose(Slot.LLM_FALLBACK, null);
        openai.answers.add("{\"who\": \"openai\"}");
        call.call(request, READER); // cached under openai's model

        providers.choose(Slot.LLM, null);
        assertThat(providers.plan().ask()).containsExactly(deepseek);
        assertThat(call.call(request, READER).value()).isEqualTo("openai"); // rule 8: never pays twice
        assertThat(deepseek.calls).isZero();

        var other = new LlmRequest("extract-resume-facts", "v1", "system", "another resume");
        assertThatThrownBy(() -> call.call(other, READER)).isInstanceOf(LlmCallFailedException.class);
        assertThat(openai.calls).isEqualTo(1); // the earlier call only: no fallback now
    }

    @Test
    void aSettingThatCannotBeReadNeverStopsACall() {
        providers.choose(Slot.LLM_FALLBACK, Slot.LLM);
        store.broken = true;

        assertThat(providers.plan().ask()).containsExactly(deepseek, openai);
    }

    @Test
    void onlyConfiguredProvidersCanBeChosenAndNeverTheSameOneTwice() {
        var alone = new AiProviders(deepseek, Optional.empty(), store);

        assertThatThrownBy(() -> alone.choose(Slot.LLM_FALLBACK, null)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("not set up");
        assertThatThrownBy(() -> alone.choose(Slot.LLM, Slot.LLM_FALLBACK)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> providers.choose(Slot.LLM, Slot.LLM)).isInstanceOf(InvalidInputException.class);
        assertThat(store.saved).isNull();
    }

    @Test
    void aSavedChoiceForAProviderNoLongerSetUpGivesWayToTheEnvironmentsOrder() {
        store.saved = new ProviderChoice(Slot.LLM_FALLBACK, Slot.LLM);
        var alone = new AiProviders(deepseek, Optional.empty(), store);

        assertThat(alone.plan().ask()).containsExactly((LlmClient) deepseek);
    }
}
