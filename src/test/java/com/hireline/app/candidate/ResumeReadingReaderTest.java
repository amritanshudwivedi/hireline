package com.hireline.app.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.core.resume.Match;

class ResumeReadingReaderTest {

    private final ObjectMapper json = new ObjectMapper();
    private final ResumeReadingReader reader = new ResumeReadingReader(List.of("B2B sales", "Cold calling", "CRM"));

    private ResumeReading read(String text) throws Exception {
        return reader.read(json.readTree(text));
    }

    @Test
    void matchesAnswersByIdNotByRetypedName() throws Exception {
        ResumeReading reading = read("""
                {"candidate_name": "Asha Verma", "facts": [
                  {"criterion_id": "C3", "match": "NO", "value": "No CRM named", "quote": ""},
                  {"criterion_id": "C1", "match": "YES", "value": "3 years", "quote": "3 years of B2B"},
                  {"criterion_id": "C2", "match": "PARTIAL", "value": "Some calls", "quote": "phone and email"}
                ]}
                """);

        assertThat(reading.candidateName()).isEqualTo("Asha Verma");
        assertThat(reading.claims()).containsExactly(
                new ResumeReading.Claim("B2B sales", Match.YES, "3 years", "3 years of B2B"),
                new ResumeReading.Claim("Cold calling", Match.PARTIAL, "Some calls", "phone and email"),
                new ResumeReading.Claim("CRM", Match.NO, "No CRM named", ""));
    }

    @Test
    void normalizesCommonSlips() throws Exception {
        ResumeReading reading = read("""
                {"name": null, "results": [
                  {"id": "c1", "met": true, "evidence": "3 years of B2B"},
                  {"criterionId": "2", "Match": "Partially met"},
                  {"criterion_id": "C3", "match": "unknown"},
                  {"criterion_id": "C9", "match": "YES"},
                  {"criterion_id": "C1", "match": "NO"}
                ]}
                """);

        assertThat(reading.candidateName()).isNull();
        assertThat(reading.claims()).extracting(ResumeReading.Claim::match)
                .containsExactly(Match.YES, Match.PARTIAL, Match.NO); // C9 ignored, duplicate C1 ignored
        assertThat(reading.claims().get(0).quote()).isEqualTo("3 years of B2B");
    }

    @Test
    void everyCriterionMustBeAnswered() {
        assertThatThrownBy(() -> read("""
                {"facts": [{"criterion_id": "C2", "match": "YES", "quote": "x"}]}
                """))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("C1, C3");
    }

    @Test
    void rejectsUnknownMatchWords() {
        assertThatThrownBy(() -> read("""
                {"facts": [{"criterion_id": "C1", "match": "maybe"},
                           {"criterion_id": "C2", "match": "YES"}, {"criterion_id": "C3", "match": "NO"}]}
                """))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("maybe");
    }

    @Test
    void inputListsOnlyCriterionNamesWithIds() {
        String input = ExtractResumeFacts.input(List.of("B2B sales", "CRM"), "resume text");

        assertThat(input).startsWith("Criteria:\nC1: B2B sales\nC2: CRM\n").contains("resume text")
                .doesNotContain("MUST").doesNotContain("weight");
    }
}
