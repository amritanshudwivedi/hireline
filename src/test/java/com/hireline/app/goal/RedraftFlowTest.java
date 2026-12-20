package com.hireline.app.goal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.RoleProfile;

/** The recruiter corrects the AI's assumptions; the AI redrafts the current draft with them. */
@HireLineIntegrationTest
class RedraftFlowTest {

    @Autowired CreateGoal createGoal;
    @Autowired RedraftRoleProfile redraft;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired RoleProfileRepository profiles;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;

    @Test
    void correctionsGoToTheAiAndReplaceTheDraftInPlace() {
        long id = drafted("Hire 20 sellers for redraft");
        RoleProfile before = profiles.findLatest(id).orElseThrow();
        HiringGoal goal = goals.find(id).orElseThrow();
        review.saveDraft(id, new ProfileDraft(goal.role(), 20, goal.deadline(), before.criteria().subList(0, 2), before.roundPlan()));
        long cacheRows = cacheRows();

        redraft.redraft(id, List.of("  Account Executives, not SDRs ", "", "Account Executives, not SDRs", "Hindi is a must"));
        awaitDone(id);

        RoleProfile after = profiles.findLatest(id).orElseThrow();
        assertThat(after.id()).isEqualTo(before.id());   // same draft, replaced in place
        assertThat(after.version()).isEqualTo(1);
        assertThat(after.isApproved()).isFalse();
        assertThat(after.criteria()).hasSize(6);         // the fake's answer replaced the recruiter's 2 rows
        assertThat(after.promptVersion()).isEqualTo("v11");
        assertThat(goals.find(id).orElseThrow().recruiterAssumptions())
                .containsExactly("Account Executives, not SDRs", "Hindi is a must"); // trimmed, blanks and repeats dropped
        assertThat(goals.find(id).orElseThrow().aiDraftAssumptions()).isNotEmpty();
        assertThat(cacheRows()).isEqualTo(cacheRows + 1); // a new AI call: the corrections changed the input
    }

    @Test
    void onlyADraftCanBeRedraftedAndOnlyWithSomethingToSay() {
        long id = drafted("Hire 3 sellers, redraft rules");

        assertThatThrownBy(() -> redraft.redraft(id, List.of(" ", "")))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("at least one");
        assertThatThrownBy(() -> redraft.redraft(id, List.of("x".repeat(301))))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("300");

        review.approve(id, "Alex Recruiter");
        assertThatThrownBy(() -> redraft.redraft(id, List.of("Account Executives")))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("approved");

        // A new version can be redrafted; the approved v1 stays as it was.
        RoleProfile v1 = profiles.findLatestApproved(id).orElseThrow();
        review.startNewVersion(id);
        redraft.redraft(id, List.of("Account Executives"));
        awaitDone(id);
        assertThat(profiles.findLatest(id).orElseThrow().version()).isEqualTo(2);
        assertThat(profiles.findLatestApproved(id)).contains(v1);
    }

    @Test
    void aNoteAboutWhoAPersonIsIsRefusedButTheAisOwnExplanationIsNot() {
        long id = drafted("Hire 3 sellers, trait notes");

        assertThatThrownBy(() -> redraft.redraft(id, List.of("Hindi is a must", "male, under 28")))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("'male, under 28' is about who a person is (\"male\")");
        assertThatThrownBy(() -> redraft.change(id, "Female candidates only"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("is about who a person is");
        assertThatThrownBy(() -> RedraftRoleProfile.checkInstruction("Max 28 years old"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Take it out and redraft");
        assertThat(goals.find(id).orElseThrow().aiDraftStatus()).isEqualTo(AiDraftStatus.DONE); // nothing started

        // The AI's own line, sent back unchanged by the box, explains a refusal in the same words: it passes.
        String aiLine = "A correction asking for a male candidate under 28 was not turned into a criterion.";
        jdbc.sql("UPDATE hiring_goal SET ai_draft_assumptions = CAST(:a AS jsonb) WHERE id = :id")
                .param("a", "[\"" + aiLine + "\"]").param("id", id).update();
        redraft.redraft(id, List.of(aiLine, "No age limit"));
        awaitDone(id);
        assertThat(goals.find(id).orElseThrow().recruiterAssumptions()).containsExactly(aiLine, "No age limit");

        // Once kept, the line is resent by "Tell the AI what to change" even after the AI stops repeating it: it passes.
        jdbc.sql("UPDATE hiring_goal SET ai_draft_assumptions = '[]'::jsonb WHERE id = :id").param("id", id).update();
        redraft.change(id, "make it more senior");
        awaitDone(id);
        assertThat(goals.find(id).orElseThrow().recruiterAssumptions()).containsExactly(aiLine, "No age limit", "make it more senior");
    }

    /** "Discard draft" drops a draft over the live version; a goal's first version cannot be discarded. */
    @Test
    void aDraftOverTheLiveVersionCanBeDiscarded() {
        long id = drafted("Hire 3 sellers, discard a draft");
        assertThatThrownBy(() -> review.discardDraft(id))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("first version");

        review.approve(id, "Alex Recruiter");
        RoleProfile v1 = profiles.findLatestApproved(id).orElseThrow();
        review.startNewVersion(id);
        assertThat(http.getForObject("/goals/" + id, String.class)).contains("data-testid=\"live-version\"")
                .contains("data-testid=\"discard-draft\"").contains("is optional");

        http.postForObject("/goals/" + id + "/profile/discard", null, String.class);

        assertThat(profiles.findLatest(id)).contains(v1); // v1 is the latest again, still approved
        assertThatThrownBy(() -> review.discardDraft(id))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("approved");
        assertThat(http.getForObject("/goals/" + id, String.class)).doesNotContain("data-testid=\"live-version\"")
                .contains("data-testid=\"start-new-version\"");

        // Not while the AI drafts; and a failed redraft of the dropped draft no longer shows once it is gone.
        review.startNewVersion(id);
        jdbc.sql("UPDATE hiring_goal SET ai_draft_status = 'DRAFTING' WHERE id = :id").param("id", id).update();
        assertThatThrownBy(() -> review.discardDraft(id)).isInstanceOf(InvalidInputException.class);
        jdbc.sql("UPDATE hiring_goal SET ai_draft_status = 'FAILED', ai_draft_error = 'test' WHERE id = :id").param("id", id).update();
        review.discardDraft(id);
        assertThat(goals.find(id).orElseThrow().aiDraftStatus()).isEqualTo(AiDraftStatus.DONE);
        assertThat(profiles.findLatest(id)).contains(v1);
    }

    @Test
    void draftCannotBeSavedOrApprovedWhileTheAiRedraftsIt() {
        long id = drafted("Hire 4 sellers, busy");
        goals.startRedraft(id, List.of("Account Executives")); // DRAFTING, as during a redraft

        assertThatThrownBy(() -> review.approve(id, "Alex Recruiter"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("redrafting");
        assertThatThrownBy(() -> redraft.redraft(id, List.of("Something else")))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("already drafting");
    }

    @Test
    void goalPageOffersCorrectionsForADraftOnly() {
        long id = drafted("Hire 5 sellers, page");
        String draftPage = http.getForObject("/goals/" + id, String.class);
        assertThat(draftPage).contains("Redraft with these").contains("name=\"assumptions\"")
                .contains("No region given, so no location criterion.");

        var form = new LinkedMultiValueMap<String, String>();
        form.add("assumptions", " ");
        assertThat(http.postForObject("/goals/" + id + "/assumptions", form, String.class))
                .contains("Add at least one correction");

        review.approve(id, "Alex Recruiter");
        String approvedPage = http.getForObject("/goals/" + id, String.class);
        assertThat(approvedPage).doesNotContain("Redraft with these").contains("The AI assumed:");
    }

    @Test
    void correctionsComeLastInTheAiInput() {
        String input = DraftRoleProfile.input(LocalDate.of(2026, 12, 18), "Hire 20 SDRs", 3, List.of("AEs, not SDRs"));
        assertThat(input).isEqualTo("""
                Today's date: 2026-12-18

                Hiring goal:
                Hire 20 SDRs

                Interview rounds wanted: 3

                Recruiter corrections (these override anything you would assume):
                - AEs, not SDRs
                """);
        assertThat(DraftRoleProfile.input(LocalDate.of(2026, 12, 18), "Hire 20 SDRs", 3, List.of()))
                .doesNotContain("Recruiter corrections");
    }

    private long drafted(String text) {
        long id = createGoal.create(text).id();
        awaitDone(id);
        return id;
    }

    private void awaitDone(long id) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
    }

    private long cacheRows() {
        return jdbc.sql("SELECT count(*) FROM llm_cache").query(Long.class).single();
    }
}
