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
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.NotOnACv;
import com.hireline.core.profile.DefaultRoundPlan;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.RoleProfile;

/** Phase 2 end to end: plain words → background AI draft (FakeLlmClient) → edit → approve → new version. */
@HireLineIntegrationTest
class GoalFlowTest {

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired RoleProfileRepository profiles;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;
    @Autowired CandidateRepository candidates;

    @Test
    void aiDraftsInBackgroundThenRecruiterEditsApprovesAndRevises() {
        long id = createdAndDrafted("Hire 20 SDRs for our B2B SaaS team by end of March");

        HiringGoal goal = goals.find(id).orElseThrow();
        assertThat(goal.role()).isEqualTo("Sales Development Representative");
        assertThat(goal.targetHires()).isEqualTo(20);
        assertThat(goal.aiDraftAssumptions()).contains("No region given, so no location criterion.");

        RoleProfile v1 = profiles.findLatest(id).orElseThrow();
        assertThat(v1.version()).isEqualTo(1);
        assertThat(v1.isApproved()).isFalse();
        assertThat(v1.model()).isEqualTo("fake");
        assertThat(v1.promptVersion()).isEqualTo("v11");
        assertThat(v1.criteria()).hasSize(6);
        // Prompt v7: nothing a CV cannot show is a resume criterion; the interview tests communication instead.
        assertThat(v1.criteria()).noneMatch(c -> NotOnACv.phrase(c.name()).isPresent());
        assertThat(v1.interviewSpec().skills()).filteredOn(skill -> skill.fromCriterion() == null)
                .singleElement().satisfies(skill -> {
                    assertThat(skill.name()).isEqualTo("Clarity of communication");
                    assertThat(skill.importance()).isEqualTo(Importance.MUST);
                });
        assertThat(jdbc.sql("SELECT count(*) FROM llm_cache WHERE prompt_name = 'draft-role-profile' AND model = 'fake'")
                .query(Long.class).single()).isPositive();

        // Recruiter lowers the target and drops the last criterion, then approves.
        List<Criterion> edited = v1.criteria().subList(0, 5);
        review.saveDraft(id, new ProfileDraft("SDR", 15, LocalDate.of(2027, 4, 30), edited, v1.roundPlan()));
        review.approve(id, "Alex Recruiter");

        RoleProfile approved = profiles.findLatest(id).orElseThrow();
        assertThat(approved.approvedBy()).isEqualTo("Alex Recruiter");
        assertThat(approved.criteria()).isEqualTo(edited);
        assertThat(goals.find(id).orElseThrow().targetHires()).isEqualTo(15);

        // Approved versions never change.
        assertThatThrownBy(() -> review.saveDraft(id, new ProfileDraft("SDR", 15, null, edited, v1.roundPlan())))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("approved");

        // Editing again opens v2 as a copy; v1 stays approved.
        RoleProfile v2 = review.startNewVersion(id);
        assertThat(v2.version()).isEqualTo(2);
        assertThat(v2.isApproved()).isFalse();
        assertThat(v2.criteria()).isEqualTo(edited);
        assertThat(review.startNewVersion(id).id()).isEqualTo(v2.id()); // only one draft at a time
    }

    @Test
    void invalidEditIsRejectedWithEveryProblem() {
        long id = createdAndDrafted("Hire 5 account executives");

        assertThatThrownBy(() -> review.saveDraft(id, new ProfileDraft("", 5, null,
                List.of(new Criterion("CRM", Importance.NICE, 12, "")), DefaultRoundPlan.PLAN)))
                .isInstanceOf(InvalidInputException.class)
                .satisfies(e -> assertThat(((InvalidInputException) e).problems()).hasSize(3));
    }

    /** Code review: a draft saved before the v7 rule (spoken English as a must-have) cannot be approved unchanged. */
    @Test
    void approvingHoldsTheDraftToTheProfileRules() {
        long id = createdAndDrafted("Hire 4 SDRs, old draft " + System.nanoTime());
        RoleProfile draft = profiles.findLatest(id).orElseThrow();
        List<Criterion> old = new java.util.ArrayList<>(draft.criteria());
        old.add(new Criterion("Clear spoken and written English", Importance.MUST, 7, ""));
        profiles.updateDraft(draft.id(), old, draft.roundPlan(), draft.interviewSpec()); // as a v6 draft was saved

        assertThatThrownBy(() -> review.approve(id, "Alex Recruiter")).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("cannot be a resume must-have");
        assertThat(profiles.findLatest(id).orElseThrow().isApproved()).isFalse();
    }

    /** Code review: the draft that goes live is the one that was checked; an edit in between stops the approval. */
    @Test
    void approvalOnlyTakesTheCriteriaThatWereChecked() {
        long id = createdAndDrafted("Hire 4 SDRs, approve race " + System.nanoTime());
        RoleProfile draft = profiles.findLatest(id).orElseThrow();
        List<Criterion> checked = draft.criteria();
        List<Criterion> edited = checked.subList(0, checked.size() - 1);
        profiles.updateDraft(draft.id(), edited, draft.roundPlan(), draft.interviewSpec()); // lands "in between"

        assertThat(profiles.approve(draft.id(), "Alex Recruiter", checked)).isFalse();
        assertThat(profiles.approve(draft.id(), "Alex Recruiter", edited)).isTrue();
    }

    @Test
    void approveNeedsAName() {
        long id = createdAndDrafted("Hire 3 sales managers");

        assertThatThrownBy(() -> review.approve(id, "  ")).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void formBindsCriteriaRowsAndApproves() {
        long id = createdAndDrafted("Hire 10 SDRs");

        var form = new LinkedMultiValueMap<String, String>();
        form.add("role", "SDR");
        form.add("targetHires", "10");
        form.add("deadline", "2027-06-30");
        form.add("criteria[0].name", "Cold calling");
        form.add("criteria[0].importance", "MUST");
        form.add("criteria[0].weight", "9");
        form.add("criteria[0].reason", "Daily work");
        // criteria[1] was removed in the browser: the gap must not matter.
        form.add("criteria[2].name", "CRM tools");
        form.add("criteria[2].importance", "NICE");
        form.add("criteria[2].weight", "3");
        form.add("criteria[3].name", "");            // added but left empty: skipped
        form.add("criteria[3].importance", "NICE");
        addRounds(form);
        form.add("action", "approve");
        form.add("approvedBy", "Alex Recruiter");

        var response = http.postForEntity("/goals/" + id + "/profile", form, String.class);

        // The test client follows the redirect back to the goal page.
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("Approved by").doesNotContain("class=\"problems\"");
        RoleProfile approved = profiles.findLatest(id).orElseThrow();
        assertThat(approved.isApproved()).isTrue();
        assertThat(approved.criteria()).containsExactly(
                new Criterion("Cold calling", Importance.MUST, 9, "Daily work"),
                new Criterion("CRM tools", Importance.NICE, 3, ""));
        assertThat(goals.find(id).orElseThrow().deadline()).isEqualTo(LocalDate.of(2027, 6, 30));
    }

    @Test
    void rowWithoutNameIsReportedNotDropped() {
        long id = createdAndDrafted("Hire 2 SDRs");

        var form = new LinkedMultiValueMap<String, String>();
        form.add("role", "SDR");
        form.add("targetHires", "2");
        form.add("criteria[0].name", "Cold calling");
        form.add("criteria[0].importance", "MUST");
        form.add("criteria[0].weight", "9");
        form.add("criteria[1].name", "");
        form.add("criteria[1].importance", "NICE");
        form.add("criteria[1].weight", "5");
        addRounds(form);
        form.add("action", "save");

        String page = http.postForObject("/goals/" + id + "/profile", form, String.class);

        assertThat(page).contains("Criterion 2 needs a name.");
        assertThat(profiles.findLatest(id).orElseThrow().criteria()).hasSize(6); // draft unchanged
    }

    @Test
    void goalPageShowsTheDraftForm() {
        long id = createdAndDrafted("Hire 20 SDRs");

        String page = http.getForObject("/goals/" + id, String.class);

        assertThat(page).contains("B2B sales experience").contains("Save and approve")
                .contains("The AI assumed. Confirm or correct").contains("No region given, so no location criterion.")
                .contains("criteria[5].name").doesNotContain("criteria[6].name"); // 6 AI rows, no padding
    }

    @Test
    void goalListShowsWhetherEachProfileNeedsApproval() {
        long draft = createdAndDrafted("Hire 4 SDRs for the list test");
        long approved = createdAndDrafted("Hire 6 SDRs for the list test");
        review.approve(approved, "Alex Recruiter");

        String list = http.getForObject("/goals", String.class);

        assertThat(rowFor(list, draft)).contains("v1 draft · needs approval");
        assertThat(rowFor(list, approved)).contains("v1 approved");
    }

    /** Hires so far of the target, counted as the dashboard counts them: people now in HIRED. */
    @Test
    void goalListShowsHiredOfTarget() {
        long id = createdAndDrafted("Hire 4 SDRs for the hired-count test");
        jdbc.sql("UPDATE hiring_goal SET target_hires = 4 WHERE id = :id").param("id", id).update();
        for (int i = 0; i < 3; i++) {
            long c = candidates.create(id, "Hired " + i, "hired.count" + i + "@example.com", "cv.txt", "CV").id();
            if (i < 2) jdbc.sql("UPDATE candidate SET stage = 'HIRED' WHERE id = :id").param("id", c).update();
        }

        String list = http.getForObject("/goals", String.class);

        assertThat(rowFor(list, id)).contains("data-hired=\"2\"").contains(">2 / 4<");
    }

    /** The HTML of the list row that links to this goal. */
    private static String rowFor(String page, long goalId) {
        int link = page.indexOf("href=\"/goals/" + goalId + "\"");
        return page.substring(link, page.indexOf("</tr>", link));
    }

    private long createdAndDrafted(String text) {
        long id = createGoal.create(text).id();
        await().atMost(Duration.ofSeconds(10))
                .until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        return id;
    }

    /** A valid 3-round plan as the form posts it: round 1 (the AI interview) sends only its name. */
    static void addRounds(LinkedMultiValueMap<String, String> form) {
        form.add("rounds[0].name", "AI sales role-play");
        form.add("rounds[1].name", "Deal review");
        form.add("rounds[1].ownerRole", "Sales manager");
        form.add("rounds[1].checks", "A mock deal end to end");
        form.add("rounds[2].name", "Final round");
        form.add("rounds[2].ownerRole", "Regional head");
        form.add("rounds[2].checks", "Territory judgement and the hiring decision");
    }
}
