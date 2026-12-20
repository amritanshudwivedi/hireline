package com.hireline.adapter.llm;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;

/**
 * Any provider that speaks the OpenAI chat-completions format: DeepSeek, OpenAI, local servers.
 * Only the base URL, model and key change.
 *
 * <p>Every failure, including an empty answer, becomes an {@link LlmException}, so the caller's
 * retry-once rule (design rule 6) covers it.
 */
public class OpenAiCompatibleLlmClient implements LlmClient {

    private final RestClient http;
    private final String model;
    private final int maxTokens;
    private final Map<String, Object> extraBody;

    public OpenAiCompatibleLlmClient(RestClient.Builder builder, String baseUrl, String apiKey, String model,
                                     int maxTokens, Map<String, Object> extraBody) {
        this.http = builder
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
        this.model = model;
        this.maxTokens = maxTokens;
        this.extraBody = Map.copyOf(extraBody);
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        Map<String, Object> body = new LinkedHashMap<>(extraBody);
        body.put("model", model);
        body.put("messages", List.of(
                Map.of("role", "system", "content", request.systemPrompt()),
                Map.of("role", "user", "content", request.userContent())));
        body.put("temperature", 0);          // same input, as close to the same answer as possible
        body.put("max_tokens", maxTokens);
        body.put("response_format", Map.of("type", "json_object"));

        JsonNode reply;
        try {
            reply = http.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new LlmException("AI provider returned HTTP " + e.getStatusCode().value() + ": "
                    + abbreviate(e.getResponseBodyAsString()), e);
        } catch (ResourceAccessException e) {
            throw new LlmException("AI provider unreachable or timed out: " + e.getMessage(), e);
        }

        // Every OpenAI-format API reports what it billed in "usage" (0 if a provider leaves it out). Read first: a reply
        // we cannot use below (cut off, empty) was still billed, and the AI usage page counts it.
        JsonNode usage = reply == null ? null : reply.path("usage");
        String replyModel = reply == null ? model : reply.path("model").asText(model);
        long in = usage == null ? 0 : usage.path("prompt_tokens").asLong(0);
        long out = usage == null ? 0 : usage.path("completion_tokens").asLong(0);
        LlmResponse billed = in + out == 0 ? null : new LlmResponse("", replyModel, request.promptVersion(), in, out);

        JsonNode choice = reply == null ? null : reply.path("choices").path(0);
        if (choice == null || choice.isMissingNode()) {
            throw new LlmException("AI provider reply has no choices", billed);
        }
        if ("length".equals(choice.path("finish_reason").asText())) {
            throw new LlmException("AI answer was cut off at max_tokens=" + maxTokens, billed);
        }
        String content = choice.path("message").path("content").asText("");
        if (content.isBlank()) {
            // DeepSeek JSON mode returns blank content when the model's output was not valid JSON.
            throw new LlmException("AI provider returned an empty answer", billed);
        }
        return new LlmResponse(content, replyModel, request.promptVersion(), in, out);
    }

    private static String abbreviate(String text) {
        return text.length() <= 300 ? text : text.substring(0, 300) + "…";
    }
}
