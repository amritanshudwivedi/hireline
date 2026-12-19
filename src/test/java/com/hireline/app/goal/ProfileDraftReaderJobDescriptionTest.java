package com.hireline.app.goal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** A slip in the job description never fails the profile draft (rule 6: normalize first). */
class ProfileDraftReaderJobDescriptionTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void aJobDescriptionSlipIsNormalizedOrDroppedNeverFatal() throws Exception {
        // Nine lines: cut to the eight allowed.
        ObjectNode draft = salesDraft();
        var lines = json.createArrayNode();
        IntStream.rangeClosed(1, 9).forEach(i -> lines.add("Task " + i));
        ((ObjectNode) draft.get("job_description")).set("responsibilities", lines);
        assertThat(new ProfileDraftReader().read(draft).jobDescription().responsibilities()).hasSize(8);

        // A plain string or an empty object: the draft stands without a JD, and an assumption says so.
        ObjectNode asText = salesDraft();
        asText.put("job_description", "We sell software.");
        AiProfileDraft read = new ProfileDraftReader().read(asText);
        assertThat(read.jobDescription()).isNull();
        assertThat(read.assumptions()).anyMatch(line -> line.contains("job description did not pass the checks"));
        assertThat(read.profile().criteria()).isNotEmpty();

        ObjectNode empty = salesDraft();
        empty.putObject("job_description");
        assertThat(new ProfileDraftReader().read(empty).jobDescription()).isNull();
    }

    /** The fake AI's default sales draft (its last scripted answer). */
    private ObjectNode salesDraft() throws Exception {
        JsonNode file = json.readTree(new ClassPathResource("fake-llm/draft-role-profile.json").getInputStream());
        JsonNode scripted = file.get("scripted");
        return (ObjectNode) scripted.get(scripted.size() - 1).get("response").deepCopy();
    }
}
