package com.hireline.adapter.llm;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Offline LLM: returns canned JSON from {@code classpath:fake-llm/<promptName>.json}.
 *
 * <p>Used by tests and by the demo when no provider is configured, so both run
 * without network or cost. Active when {@code hireline.llm.provider=fake} (the default).
 */
@Component
@ConditionalOnProperty(name = "hireline.llm.provider", havingValue = "fake", matchIfMissing = true)
public class FakeLlmClient implements LlmClient {

    public static final String MODEL = "fake";
    private static final String CANNED_DIR = "fake-llm/";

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
            return new LlmResponse(json, MODEL, request.promptVersion());
        } catch (IOException e) {
            throw new LlmException("Could not read canned response for '" + request.promptName() + "'", e);
        }
    }
}
