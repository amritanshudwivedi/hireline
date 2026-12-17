package com.hireline.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;
import org.junit.jupiter.api.Test;

class FakeLlmClientTest {

    private final FakeLlmClient client = new FakeLlmClient();

    @Test
    void returnsCannedJsonAndTraceInfo() {
        LlmResponse response = client.complete(new LlmRequest("ping", "v1", "system", "hello"));

        assertThat(response.rawJson()).contains("\"status\": \"ok\"");
        assertThat(response.model()).isEqualTo(FakeLlmClient.MODEL);
        assertThat(response.promptVersion()).isEqualTo("v1");
    }

    @Test
    void failsClearlyForUnknownPrompt() {
        assertThatThrownBy(() -> client.complete(new LlmRequest("no-such-prompt", "v1", "system", "hello")))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("no-such-prompt");
    }
}
