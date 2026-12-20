package com.hireline.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.hireline.core.port.LlmException;
import com.hireline.core.port.LlmRequest;
import com.hireline.core.port.LlmResponse;

/** Offline: a mock server stands in for DeepSeek / OpenAI. */
class OpenAiCompatibleLlmClientTest {

    private static final LlmRequest REQUEST = new LlmRequest("draft-role-profile", "v2", "Return JSON.", "Hire 20 SDRs");

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final OpenAiCompatibleLlmClient client = new OpenAiCompatibleLlmClient(
            builder, "https://llm.example.test", "test-key", "deepseek-flash", 4000,
            Map.of("thinking", Map.of("type", "disabled")));

    @Test
    void sendsChatCompletionInJsonModeAndReadsTheAnswer() {
        server.expect(requestTo("https://llm.example.test/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(jsonPath("$.model").value("deepseek-flash"))
                .andExpect(jsonPath("$.messages[0].role").value("system"))
                .andExpect(jsonPath("$.messages[0].content").value("Return JSON."))
                .andExpect(jsonPath("$.messages[1].role").value("user"))
                .andExpect(jsonPath("$.messages[1].content").value("Hire 20 SDRs"))
                .andExpect(jsonPath("$.response_format.type").value("json_object"))
                .andExpect(jsonPath("$.temperature").value(0))
                .andExpect(jsonPath("$.max_tokens").value(4000))
                .andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andRespond(withSuccess(reply("{\\\"ok\\\": true}", "stop"), MediaType.APPLICATION_JSON));

        LlmResponse response = client.complete(REQUEST);

        assertThat(response.rawJson()).isEqualTo("{\"ok\": true}");
        assertThat(response.model()).isEqualTo("deepseek-flash-1214"); // as reported by the provider
        assertThat(response.promptVersion()).isEqualTo("v2");
        assertThat(response.inputTokens()).isEqualTo(120); // what the provider billed
        assertThat(response.outputTokens()).isEqualTo(30);
        server.verify();
    }

    @Test
    void forOpenAiTheLimitFieldIsConfiguredAndAnEmptyTemperatureIsLeftOut() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer openAi = MockRestServiceServer.bindTo(builder).build();
        var fallback = new OpenAiCompatibleLlmClient(builder, "https://api.openai.example.test/v1", "k", "openai-model",
                4000, Map.of(), "max_completion_tokens", null);
        openAi.expect(requestTo("https://api.openai.example.test/v1/chat/completions"))
                .andExpect(jsonPath("$.max_completion_tokens").value(4000))
                .andExpect(jsonPath("$.max_tokens").doesNotExist())
                .andExpect(jsonPath("$.temperature").doesNotExist())
                .andRespond(withSuccess(reply("{\\\"ok\\\": true}", "stop"), MediaType.APPLICATION_JSON));

        assertThat(fallback.complete(REQUEST).rawJson()).isEqualTo("{\"ok\": true}");
        openAi.verify();
    }

    @Test
    void httpErrorBecomesLlmException() {
        server.expect(requestTo("https://llm.example.test/chat/completions"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("{\"error\": \"invalid key\"}"));

        assertThatThrownBy(() -> client.complete(REQUEST))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("401")
                .hasMessageContaining("invalid key")
                .hasMessageNotContaining("test-key");
    }

    @Test
    void blankAnswerBecomesLlmException() {
        server.expect(requestTo("https://llm.example.test/chat/completions"))
                .andRespond(withSuccess(reply("   ", "stop"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.complete(REQUEST))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("empty");
    }

    @Test
    void cutOffAnswerBecomesLlmException() {
        server.expect(requestTo("https://llm.example.test/chat/completions"))
                .andRespond(withSuccess(reply("{\\\"ok\\\": tr", "length"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.complete(REQUEST))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("max_tokens")
                .satisfies(e -> assertThat(((LlmException) e).billed()).hasValueSatisfying(billed -> {
                    assertThat(billed.inputTokens()).isEqualTo(120); // billed, though unusable: counted as refused
                    assertThat(billed.outputTokens()).isEqualTo(30);
                }));
    }

    private static String reply(String escapedContent, String finishReason) {
        return """
                {"model": "deepseek-flash-1214",
                 "choices": [{"message": {"role": "assistant", "content": "%s"}, "finish_reason": "%s"}],
                 "usage": {"prompt_tokens": 120, "completion_tokens": 30, "total_tokens": 150}}
                """.formatted(escapedContent, finishReason);
    }
}
