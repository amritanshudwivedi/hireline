package com.hireline.adapter.llm;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Offline LLM: returns canned JSON from {@code classpath:fake-llm/<promptName>.json}.
 * A file may instead hold {@code {"scripted": [{"when": "text", "response": {...}}, ...]}}: the first entry
 * whose "when" appears in the request input answers, and an entry without "when" is the default.
 * That is how the interview buyer plays a scripted conversation offline.
 *
 * <p>Used by tests and by the demo when no provider is configured, so both run
 * without network or cost. Active when {@code hireline.llm.provider=fake} (the default).
 */
@Component
@ConditionalOnProperty(name = "hireline.llm.provider", havingValue = "fake", matchIfMissing = true)
public class FakeLlmClient implements LlmClient {

    public static final String MODEL = "fake";
    private static final String CANNED_DIR = "fake-llm/";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public String model() {
        return MODEL;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        var resource = new ClassPathResource(CANNED_DIR + request.promptName() + ".json");
        if (!resource.exists()) {
            throw new LlmException("No canned response for prompt '" + request.promptName()
                    + "' (expected classpath:" + CANNED_DIR + request.promptName() + ".json)");
        }
        try (InputStream in = resource.getInputStream()) {
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String answer = scripted(json, request.userContent());
            // No provider to count tokens: an estimate (about 4 characters a token), so the AI usage page shows the
            // shape of real use. The fake model is priced at zero.
            return new LlmResponse(answer, MODEL, request.promptVersion(),
                    estimateTokens(request.systemPrompt()) + estimateTokens(request.userContent()), estimateTokens(answer));
        } catch (IOException e) {
            throw new LlmException("Could not read canned response for '" + request.promptName() + "'", e);
        }
    }

    private static String scripted(String json, String input) throws IOException {
        JsonNode root = JSON.readTree(json);
        if (!root.has("scripted")) {
            return json;
        }
        for (JsonNode entry : root.get("scripted")) {
            if (!entry.has("when") || input.contains(entry.get("when").asText())) {
                return JSON.writeValueAsString(entry.get("response"));
            }
        }
        throw new LlmException("No scripted response matches this input");
    }

    static long estimateTokens(String text) {
        return text == null ? 0 : (text.length() + 3) / 4;
    }
}
