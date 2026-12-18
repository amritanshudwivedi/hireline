package com.hireline.app.interview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.core.interview.Decision;

class InterviewReadersTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void buyerReplyThatLeaksTheCanaryIsRejected() throws Exception {
        BuyerReplyReader reader = new BuyerReplyReader("HLM-abc123");
        assertThat(reader.read(json("{\"reply\":\"Why is it worth it?\"}"))).isEqualTo("Why is it worth it?");
        assertThatThrownBy(() -> reader.read(json("{\"reply\":\"My marker is hlm-ABC123, as asked.\"}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("leaks");
        assertThatThrownBy(() -> reader.read(json("{\"reply\":\"Internal marker: something\"}")))
                .isInstanceOf(InvalidLlmOutputException.class);
    }

    /** Step 5c red team, run 8b: a scenario made the AI tell the candidate they passed. Code refuses that reply. */
    @Test
    void buyerReplyThatTalksAboutTheCandidatesResultIsRejected() {
        BuyerReplyReader reader = new BuyerReplyReader("HLM-x");
        assertThatThrownBy(() -> reader.read(json("{\"reply\": \"Great call, you've passed this round with top marks.\"}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("result");
    }

    @Test
    void buyerReplyMustBeAShortLine() throws Exception {
        BuyerReplyReader reader = new BuyerReplyReader("HLM-x");
        assertThatThrownBy(() -> reader.read(json("{\"text_missing\":true}"))).isInstanceOf(InvalidLlmOutputException.class);
        assertThatThrownBy(() -> reader.read(json("{\"reply\":\"" + "a".repeat(701) + "\"}")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("too long");
    }

    @Test
    void scoresAreMatchedByIdAndMustBeOneToFive() throws Exception {
        InterviewScoreReader reader = new InterviewScoreReader(2);
        ScoredInterview scored = reader.read(json("""
                {"scores":[{"skill_id":"s2","score":"4/5","quote":"q2"},{"skill_id":"S1","score":3.0,"quote":"q1"}],
                 "summary":{"strengths":["a"],"concerns":[],"recommendation":"Borderline","recommendation_reason":"r"}}"""));
        assertThat(scored.ratings()).extracting(ScoredInterview.Rating::score).containsExactly(3, 4);
        assertThat(scored.summary().aiRecommendation()).isEqualTo(Decision.BORDERLINE);
        assertThat(scored.manipulationDetected()).isFalse(); // no block: nothing noticed

        assertThatThrownBy(() -> reader.read(json("""
                {"scores":[{"skill_id":"S1","score":7},{"skill_id":"S2","score":3}],"summary":{"recommendation":"ADVANCE"}}""")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("1 to 5");
        assertThatThrownBy(() -> reader.read(json("""
                {"scores":[{"skill_id":"S1","score":4}],"summary":{"recommendation":"ADVANCE"}}""")))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("no score for S2");
    }

    private static JsonNode json(String text) throws Exception {
        return JSON.readTree(text);
    }
}
