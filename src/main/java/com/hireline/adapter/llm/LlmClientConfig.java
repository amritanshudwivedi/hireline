package com.hireline.adapter.llm;

import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.port.FallbackLlm;
import com.hireline.core.port.LlmClient;

/**
 * Chooses the LLM provider from hireline.llm.provider.
 * "fake" is {@link FakeLlmClient} (its own @Component); "openai-compatible" is built here.
 */
@Configuration
@EnableConfigurationProperties({LlmProperties.class, FallbackLlmProperties.class})
class LlmClientConfig {

    @Bean
    @ConditionalOnProperty(name = "hireline.llm.provider", havingValue = "openai-compatible")
    LlmClient openAiCompatibleLlmClient(LlmProperties props, RestClient.Builder builder, ObjectMapper json) {
        // Fail at startup, not on the first background job.
        if (props.apiKey() == null || props.apiKey().isBlank()) {
            throw new IllegalStateException("LLM_API_KEY must be set when LLM_PROVIDER=openai-compatible");
        }
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(props.connectTimeout());
        timeouts.setReadTimeout(props.readTimeout());

        return new OpenAiCompatibleLlmClient(builder.requestFactory(timeouts), props.baseUrl(), props.apiKey(),
                props.model(), props.maxTokens(), extraBody(props.extraBodyJson(), json));
    }

    /**
     * The second provider, tried when the main one fails (StructuredLlmCall). Off unless configured, and never behind
     * the fake AI: tests and the offline demo must not reach a paid provider, whatever a local .env says (rule 9).
     */
    @Bean
    @ConditionalOnExpression("'${hireline.llm.provider:fake}' == 'openai-compatible' "
            + "and '${hireline.llm.fallback.provider:none}' == 'openai-compatible'")
    FallbackLlm fallbackLlm(FallbackLlmProperties fallback, LlmProperties main, RestClient.Builder builder,
                            ObjectMapper json) {
        if (fallback.apiKey() == null || fallback.apiKey().isBlank()) {
            throw new IllegalStateException("LLM_FALLBACK_API_KEY must be set when LLM_FALLBACK_PROVIDER=openai-compatible");
        }
        if (fallback.model() == null || fallback.model().isBlank()) {
            throw new IllegalStateException("LLM_FALLBACK_MODEL must be set when LLM_FALLBACK_PROVIDER=openai-compatible");
        }
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(main.connectTimeout());
        timeouts.setReadTimeout(main.readTimeout());
        return new FallbackLlm(new OpenAiCompatibleLlmClient(builder.requestFactory(timeouts), fallback.baseUrl(),
                fallback.apiKey(), fallback.model(), fallback.maxTokens(), extraBody(fallback.extraBodyJson(), json),
                fallback.tokenLimitField(), fallback.temperature()));
    }

    private static Map<String, Object> extraBody(String extraBodyJson, ObjectMapper json) {
        if (extraBodyJson == null || extraBodyJson.isBlank()) {
            return Map.of();
        }
        try {
            return json.readValue(extraBodyJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("LLM_EXTRA_BODY_JSON is not a JSON object: " + extraBodyJson, e);
        }
    }
}
