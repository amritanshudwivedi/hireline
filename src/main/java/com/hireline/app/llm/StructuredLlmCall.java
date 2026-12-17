package com.hireline.app.llm;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.port.LlmClient;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;

/**
 * Calls the LLM and turns its answer into a checked Java value (design rule 6):
 * call → strip code fence → parse JSON → reader normalizes and validates → on any failure retry once → give up.
 * Shared by every AI step (role profile, resume facts, interview scoring).
 */
@Component
public class StructuredLlmCall {

    /** First try plus one retry. */
    static final int MAX_ATTEMPTS = 2;

    private static final Logger log = LoggerFactory.getLogger(StructuredLlmCall.class);

    private final LlmClient llm;
    private final ObjectMapper json;

    public StructuredLlmCall(LlmClient llm, ObjectMapper json) {
        this.llm = llm;
        this.json = json;
    }

    /** Turns parsed JSON into T, or throws {@link InvalidLlmOutputException}. */
    @FunctionalInterface
    public interface OutputReader<T> {
        T read(JsonNode output);
    }

    /** The checked value plus where it came from, to save alongside it (design rule 7). */
    public record Result<T>(T value, String model, String promptVersion) {
    }

    /** @throws LlmCallFailedException if every attempt failed */
    public <T> Result<T> call(LlmRequest request, OutputReader<T> reader) {
        List<String> failures = new ArrayList<>();
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                LlmResponse response = llm.complete(request);
                JsonNode output = json.readTree(stripCodeFence(response.rawJson()));
                return new Result<>(reader.read(output), response.model(), response.promptVersion());
            } catch (LlmException | JsonProcessingException | InvalidLlmOutputException e) {
                log.warn("AI call '{}' attempt {} of {} failed: {}",
                        request.promptName(), attempt, MAX_ATTEMPTS, e.getMessage());
                failures.add(e.getMessage());
            }
        }
        throw new LlmCallFailedException(request.promptName(), failures);
    }

    /** Models often wrap JSON in ```json ... ``` despite being told not to. */
    static String stripCodeFence(String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.startsWith("```")) {
            int firstLineEnd = text.indexOf('\n');
            int closingFence = text.lastIndexOf("```");
            if (firstLineEnd > 0 && closingFence > firstLineEnd) {
                return text.substring(firstLineEnd + 1, closingFence).strip();
            }
        }
        return text;
    }
}
