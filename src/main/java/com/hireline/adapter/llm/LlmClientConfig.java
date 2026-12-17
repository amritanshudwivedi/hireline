package com.hireline.adapter.llm;

import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.port.LlmClient;

/**
 * Chooses the LLM provider from hireline.llm.provider.
 * "fake" is {@link FakeLlmClient} (its own @Component); "openai-compatible" is built here.
 */
@Configuration
@EnableConfigurationProperties(LlmProperties.class)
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
