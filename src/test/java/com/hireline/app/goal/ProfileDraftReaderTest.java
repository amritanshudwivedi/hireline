package com.hireline.app.goal;

import static com.hireline.core.profile.Importance.MUST;
import static com.hireline.core.profile.Importance.NICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.app.llm.InvalidLlmOutputException;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundOwner;
import com.hireline.core.profile.RoundPlan;

class ProfileDraftReaderTest {

    private final ObjectMapper json = new ObjectMapper();
    private final ProfileDraftReader reader = new ProfileDraftReader();

    static final String PLAN = """
            [{"name": "AI sales role-play", "owner": "AI", "checks": ""},
             {"name": "Deal review", "owner": "human", "owner_role": "Sales manager", "checks": "A mock deal"},
             {"name": "Final round", "owner": "HUMAN", "role": "Regional head", "what_it_checks": "The decision"}]""";

    private ProfileDraft read(String text) throws Exception {
        return reader.read(json.readTree(withPlan(text))).profile();
    }

    /** These tests are about other fields: give each answer a valid round plan unless it has one. */
    private static String withPlan(String text) {
        if (text.contains("round_plan")) {
            return text;
        }
        String body = text.strip();
        return body.substring(0, body.length() - 1) + ", \"round_plan\": " + PLAN + "}";
    }

    @Test
    void readsTheDocumentedShape() throws Exception {
        ProfileDraft draft = read("""
                {"role": "SDR", "target_hires": 20, "deadline": "2027-03-31",
                 "criteria": [{"name": "B2B sales", "importance": "MUST", "weight": 8, "reason": "core"}]}
                """);

        assertThat(draft.role()).isEqualTo("SDR");
        assertThat(draft.targetHires()).isEqualTo(20);
        assertThat(draft.deadline()).isEqualTo(LocalDate.of(2027, 3, 31));
        assertThat(draft.criteria()).containsExactly(new Criterion("B2B sales", MUST, 8, "core"));
    }

    @Test
    void normalizesCommonSlips() throws Exception {
        ProfileDraft draft = read("""
                {"Job-Title": "SDR", "targetHires": "20 people", "deadline": "2027-03-31T00:00:00Z",
                 "requirements": [
                   {"criterion": "B2B sales", "type": "must-have", "weight": "8/10", "why": "core"},
                   {"skill": "CRM", "must_have": false, "weight": 4.4},
                   {"name": "SaaS", "priority": "Preferred", "score": "5"}
                 ]}
                """);

        assertThat(draft.role()).isEqualTo("SDR");
        assertThat(draft.targetHires()).isEqualTo(20);
        assertThat(draft.deadline()).isEqualTo(LocalDate.of(2027, 3, 31));
        assertThat(draft.criteria()).containsExactly(
                new Criterion("B2B sales", MUST, 8, "core"),
                new Criterion("CRM", NICE, 4, ""),
                new Criterion("SaaS", NICE, 5, ""));
    }

    @Test
    void readsAssumptionsAndTreatsThemAsOptional() throws Exception {
        AiProfileDraft withAssumptions = reader.read(json.readTree(withPlan("""
                {"role": "SDR", "target_hires": 1,
                 "criteria": [{"name": "B2B sales", "importance": "MUST", "weight": 8}],
                 "assumptions": ["No number of hires given, so 1.", "  "]}
                """)));
        AiProfileDraft without = reader.read(json.readTree(withPlan("""
                {"role": "SDR", "target_hires": 1,
                 "criteria": [{"name": "B2B sales", "importance": "MUST", "weight": 8}]}
                """)));

        assertThat(withAssumptions.assumptions()).containsExactly("No number of hires given, so 1.");
        assertThat(without.assumptions()).isEmpty();
    }

    @Test
    void rejectsAssumptionsThatAreNotSentences() {
        assertThatThrownBy(() -> read("""
                {"role": "SDR", "target_hires": 1,
                 "criteria": [{"name": "B2B sales", "importance": "MUST", "weight": 8}],
                 "assumptions": "none"}
                """))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("assumptions");
    }

    @Test
    void rejectsUnknownImportance() {
        assertThatThrownBy(() -> read("""
                {"role": "SDR", "target_hires": 20,
                 "criteria": [{"name": "B2B sales", "importance": "very", "weight": 8}]}
                """))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("importance");
    }

    @Test
    void appliesProfileRules() {
        assertThatThrownBy(() -> read("""
                {"role": "SDR", "target_hires": 20,
                 "criteria": [{"name": "CRM", "importance": "NICE", "weight": 4}]}
                """))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("must-have");
    }

    @Test
    void readsTheRoundPlanWithCommonSlips() throws Exception {
        RoundPlan plan = read("{\"role\": \"SDR\", \"target_hires\": 1, \"criteria\": "
                + "[{\"name\": \"B2B sales\", \"importance\": \"MUST\", \"weight\": 8}]}").roundPlan();

        assertThat(plan.rounds()).extracting(Round::owner).containsExactly(RoundOwner.AI, RoundOwner.HUMAN, RoundOwner.HUMAN);
        assertThat(plan.round(2).ownerRole()).isEqualTo("Sales manager");
        assertThat(plan.round(3)).isEqualTo(new Round("Final round", RoundOwner.HUMAN, "Regional head", "The decision"));
    }

    @Test
    void rejectsAPlanThatBreaksTheRules() {
        String criteria = "\"criteria\": [{\"name\": \"B2B sales\", \"importance\": \"MUST\", \"weight\": 8}]";
        assertThatThrownBy(() -> read("{\"role\": \"SDR\", \"target_hires\": 1, " + criteria + ", \"round_plan\": "
                + "[{\"name\": \"Phone screen\", \"owner\": \"HUMAN\", \"owner_role\": \"Recruiter\", \"checks\": \"Basics\"},"
                + " {\"name\": \"AI role-play\", \"owner\": \"AI\"}]}"))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("3 to 7 rounds").hasMessageContaining("Round 1 must be the AI interview")
                .hasMessageContaining("Round 2 must be run by a person");
        assertThatThrownBy(() -> read("{\"role\": \"SDR\", \"target_hires\": 1, " + criteria + ", \"round_plan\": \"none\"}"))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("round_plan");
    }

    @Test
    void planMustHaveTheNumberOfRoundsTheRecruiterAskedFor() throws Exception {
        String answer = withPlan("{\"role\": \"SDR\", \"target_hires\": 1, \"criteria\": "
                + "[{\"name\": \"B2B sales\", \"importance\": \"MUST\", \"weight\": 8}]}");
        assertThat(new ProfileDraftReader(3).read(json.readTree(answer)).profile().roundPlan().size()).isEqualTo(3);
        assertThatThrownBy(() -> new ProfileDraftReader(4).read(json.readTree(answer)))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("The recruiter asked for 4 rounds, got 3.");
    }

    @Test
    void rejectsMissingCriteria() {
        assertThatThrownBy(() -> read("{\"role\": \"SDR\", \"target_hires\": 20}"))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining("criteria");
    }
}
