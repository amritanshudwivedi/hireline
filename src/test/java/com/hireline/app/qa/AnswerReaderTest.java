package com.hireline.app.qa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.InvalidLlmOutputException;

class AnswerReaderTest {

    private final ObjectMapper json = new ObjectMapper();
    private final AnswerReader reader = new AnswerReader(Set.of("company", "team", "job", "process"));

    @Test
    void anAnswerCitesOnlyTheSourcesItWasGiven() throws Exception {
        AnswerReader.Answer ok = reader.read(json.readTree(
                "{\"answer\": \"You would join a team of 12 SDRs.\", \"sources\": [\"Team\", \"team\", \"process\"]}"));
        assertThat(ok.forRecruiter()).isFalse();
        assertThat(ok.sources()).containsExactly("team", "process"); // lower case, no duplicates
        // One id as a plain string is read as a list.
        assertThat(reader.read(json.readTree("{\"answer\": \"In Pune.\", \"source\": \"company\"}")).sources())
                .containsExactly("company");

        assertThatThrownBy(() -> reader.read(json.readTree("{\"answer\": \"12 SDRs.\"}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("cites no source");
        assertThatThrownBy(() -> reader.read(json.readTree("{\"answer\": \"12 SDRs.\", \"sources\": [\"glassdoor\"]}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("not one of the sources");
        assertThatThrownBy(() -> reader.read(json.readTree("{\"sources\": [\"team\"]}")))
                .isInstanceOf(InvalidLlmOutputException.class);
        assertThatThrownBy(() -> reader.read(json.readTree("{\"answer\": \"" + "x".repeat(1300) + "\", \"sources\": [\"team\"]}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("at most");
    }

    @Test
    void anAnswerNeverTalksAboutAResult() throws Exception {
        assertThatThrownBy(() -> reader.read(json.readTree(
                "{\"answer\": \"Good news: you passed the interview.\", \"sources\": [\"process\"]}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("result");
        assertThatThrownBy(() -> reader.read(json.readTree(
                "{\"answer\": \"Your score is high.\", \"sources\": [\"process\"]}")))
                .isInstanceOf(InvalidLlmOutputException.class);
        assertThatThrownBy(() -> reader.read(json.readTree(
                "{\"answer\": \"You have been shortlisted.\", \"sources\": [\"process\"]}")))
                .isInstanceOf(InvalidLlmOutputException.class);
        // Describing the process is what the Q&A is for.
        for (String process : new String[] {
                "If it goes well, you move on to the next round with the sales manager.",
                "A person reviews the interview and decides; you hear by email whether you pass the round.",
                "Round 2 checks your scores in no way: it is a conversation with the sales manager."}) {
            assertThat(reader.read(json.readTree("{\"answer\": " + json.writeValueAsString(process)
                    + ", \"sources\": [\"process\"]}")).text()).isEqualTo(process);
        }
    }

    @Test
    void passingToTheRecruiterIsAlwaysAValidAnswer() throws Exception {
        AnswerReader.Answer passed = reader.read(json.readTree("{\"pass_to_recruiter\": \"true\", \"reason\": \"No salary in the sources.\"}"));
        assertThat(passed.forRecruiter()).isTrue();
        assertThat(passed.reason()).isEqualTo("No salary in the sources.");
        assertThat(reader.read(json.readTree("{\"pass_to_recruiter\": true}")).reason())
                .isEqualTo("The approved sources do not answer it.");
    }
}
