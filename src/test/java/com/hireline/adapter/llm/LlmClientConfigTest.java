package com.hireline.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.hireline.core.port.LlmClient;

/** Provider selection, without starting the app or calling anything. */
class LlmClientConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(LlmClientConfig.class, FakeLlmClient.class)
            .withPropertyValues(
                    "hireline.llm.base-url=https://api.deepseek.com",
                    "hireline.llm.model=deepseek-flash",
                    "hireline.llm.max-tokens=4000",
                    "hireline.llm.connect-timeout=5s",
                    "hireline.llm.read-timeout=120s");

    @Test
    void fakeIsTheDefault() {
        context.run(ctx -> assertThat(ctx.getBean(LlmClient.class)).isInstanceOf(FakeLlmClient.class));
    }

    @Test
    void openAiCompatibleNeedsAKey() {
        context.withPropertyValues("hireline.llm.provider=openai-compatible")
                .run(ctx -> assertThat(ctx).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("LLM_API_KEY must be set"));
    }

    @Test
    void openAiCompatibleWithKeyUsesTheConfiguredModel() {
        context.withPropertyValues(
                        "hireline.llm.provider=openai-compatible",
                        "hireline.llm.api-key=test-key",
                        "hireline.llm.extra-body-json={\"thinking\":{\"type\":\"disabled\"}}")
                .run(ctx -> {
                    LlmClient client = ctx.getBean(LlmClient.class);
                    assertThat(client).isInstanceOf(OpenAiCompatibleLlmClient.class);
                    assertThat(client.model()).isEqualTo("deepseek-flash");
                });
    }

    @Test
    void noFallbackByDefault() {
        context.run(ctx -> assertThat(ctx).doesNotHaveBean(com.hireline.core.port.FallbackLlm.class));
    }

    private static final String[] FALLBACK = {
            "hireline.llm.provider=openai-compatible",
            "hireline.llm.api-key=main-key",
            "hireline.llm.fallback.provider=openai-compatible",
            "hireline.llm.fallback.base-url=https://api.openai.com/v1",
            "hireline.llm.fallback.max-tokens=4000",
            "hireline.llm.fallback.token-limit-field=max_completion_tokens",
            "hireline.llm.fallback.temperature=",
            "hireline.llm.fallback.extra-body-json={}"};

    @Test
    void theFallbackNeedsAKeyAndAModel() {
        context.withPropertyValues(FALLBACK).withPropertyValues("hireline.llm.fallback.model=openai-model")
                .run(ctx -> assertThat(ctx).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("LLM_FALLBACK_API_KEY must be set"));
        context.withPropertyValues(FALLBACK).withPropertyValues("hireline.llm.fallback.api-key=k")
                .run(ctx -> assertThat(ctx).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("LLM_FALLBACK_MODEL must be set"));
    }

    @Test
    void aConfiguredFallbackUsesItsOwnModelAndAnEmptyTemperatureIsLeftOut() {
        context.withPropertyValues(FALLBACK)
                .withPropertyValues("hireline.llm.fallback.api-key=k", "hireline.llm.fallback.model=openai-model")
                .run(ctx -> {
                    assertThat(ctx.getBean(com.hireline.core.port.FallbackLlm.class).client().model())
                            .isEqualTo("openai-model");
                    assertThat(ctx.getBean(FallbackLlmProperties.class).temperature()).isNull();
                    assertThat(ctx.getBean(LlmClient.class).model()).isEqualTo("deepseek-flash"); // main unchanged
                });
    }

    /** Found in review: a local .env turning the fallback on must never send tests or the offline demo to it. */
    @Test
    void neverAFallbackBehindTheFakeAi() {
        context.withPropertyValues(FALLBACK).withPropertyValues("hireline.llm.provider=fake",
                        "hireline.llm.fallback.api-key=k", "hireline.llm.fallback.model=openai-model")
                .run(ctx -> {
                    assertThat(ctx).doesNotHaveBean(com.hireline.core.port.FallbackLlm.class);
                    assertThat(ctx.getBean(LlmClient.class)).isInstanceOf(FakeLlmClient.class);
                });
    }

    @Test
    void propertiesNeverPrintTheKey() {
        var props = new LlmProperties("openai-compatible", "https://x", "secret-key", "m", 1, null, null, null);

        assertThat(props.toString()).doesNotContain("secret-key").contains("apiKey=<set>");
        assertThat(new FallbackLlmProperties("openai-compatible", "https://x", "secret-key", "m", 1, "f", null, null)
                .toString()).doesNotContain("secret-key").contains("apiKey=<set>");
    }
}
