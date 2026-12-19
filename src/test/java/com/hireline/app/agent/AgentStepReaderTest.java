package com.hireline.app.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.core.agent.AgentCall;

class AgentStepReaderTest {

    private final ObjectMapper json = new ObjectMapper();
    private final AgentStepReader reader = new AgentStepReader();

    @Test
    void smallSlipsAreNormalized() throws Exception {
        AgentCall.Step step = reader.read(json.readTree("""
                {"toolCalls": [{"name": "Get-Forecast"}, {"tool": "propose", "optionId": "r1", "reason": "Short on hires."},
                               {"tool": "finish", "summary": "Done."}]}
                """));
        assertThat(step.calls()).extracting(AgentCall::tool).containsExactly("get_forecast", "propose", "finish");
        assertThat(step.calls().get(1).option()).isEqualTo("R1");
        assertThat(step.calls().get(1).why()).isEqualTo("Short on hires.");
    }

    @Test
    void anUnknownToolTooManyCallsOrAProposeWithoutAReasonIsInvalid() {
        assertThatThrownBy(() -> reader.read(json.readTree("{\"calls\": [{\"tool\": \"move_candidate\"}]}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("unknown tool");
        assertThatThrownBy(() -> reader.read(json.readTree("{\"calls\": [" + "{\"tool\": \"get_forecast\"},".repeat(8)
                + "{\"tool\": \"finish\"}]}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("at most 8");
        assertThatThrownBy(() -> reader.read(json.readTree("{\"calls\": [{\"tool\": \"propose\", \"option\": \"E1\"}]}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("needs an option and a why");
        assertThatThrownBy(() -> reader.read(json.readTree("{\"calls\": []}")))
                .isInstanceOf(InvalidLlmOutputException.class);
    }
}
