package com.hireline.app.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;

class StructuredLlmCallTest {

    private static final LlmRequest REQUEST = new LlmRequest("test-prompt", "v3", "system", "input");

    /** Accepts {"ok": true} only. */
    private static final StructuredLlmCall.OutputReader<String> READER = json -> {
        if (!json.path("ok").asBoolean()) {
            throw new InvalidLlmOutputException("missing ok");
        }
        return "accepted";
    };

    private final Deque<Supplier<String>> answers = new ArrayDeque<>();
    private int calls;

    private final StructuredLlmCall call = new StructuredLlmCall(request -> {
        calls++;
        return new LlmResponse(answers.removeFirst().get(), "test-model", request.promptVersion());
    }, new ObjectMapper());

    @Test
    void returnsValueWithTraceInfo() {
        answers.add(() -> "{\"ok\": true}");

        var result = call.call(REQUEST, READER);

        assertThat(result.value()).isEqualTo("accepted");
        assertThat(result.model()).isEqualTo("test-model");
        assertThat(result.promptVersion()).isEqualTo("v3");
        assertThat(calls).isEqualTo(1);
    }

    @Test
    void stripsMarkdownCodeFence() {
        answers.add(() -> "```json\n{\"ok\": true}\n```");

        assertThat(call.call(REQUEST, READER).value()).isEqualTo("accepted");
    }

    @Test
    void retriesOnceAfterBadOutput() {
        answers.add(() -> "Sure! Here is your JSON:");
        answers.add(() -> "{\"ok\": true}");

        assertThat(call.call(REQUEST, READER).value()).isEqualTo("accepted");
        assertThat(calls).isEqualTo(2);
    }

    @Test
    void retriesOnceAfterProviderError() {
        answers.add(() -> {
            throw new LlmException("timeout");
        });
        answers.add(() -> "{\"ok\": true}");

        assertThat(call.call(REQUEST, READER).value()).isEqualTo("accepted");
    }

    @Test
    void givesUpAfterTwoBadAttempts() {
        answers.addAll(List.of(() -> "{\"ok\": false}", () -> "{\"ok\": false}", () -> "{\"ok\": true}"));

        assertThatThrownBy(() -> call.call(REQUEST, READER))
                .isInstanceOf(LlmCallFailedException.class)
                .hasMessageContaining("test-prompt")
                .hasMessageContaining("missing ok");
        assertThat(calls).isEqualTo(2);
    }
}
