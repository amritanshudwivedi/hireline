package com.hireline.app.goal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.PlanInUse;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.RoundOwner;

/** Phase 5a: the round plan is drafted with the profile, edited and approved with it, and versioned with it. */
@HireLineIntegrationTest
class RoundPlanFlowTest {

    private static final String RUBRIC_CHECKS = "AI role-play with a buyer: Discovery questions, Objection handling, "
            + "Value articulation, Clarity of communication, Asking for next steps.";

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired RoleProfileRepository profiles;
    @Autowired RoundPlans roundPlans;
    @Autowired JdbcClient jdbc;
    @Autowired TestRestTemplate http;

    @Test
    void aiDraftsTheNumberOfRoundsAskedForAndRoundOneSaysWhatTheInterviewReallyChecks() {
        long id = drafted("Hire 8 SDRs, round plan test", 4);
        RoleProfile draft = profiles.findLatest(id).orElseThrow();

        assertThat(draft.roundPlan().rounds()).extracting(r -> r.name())
                .containsExactly("AI sales role-play", "Deal review", "Final round", "Culture fit");
        assertThat(draft.roundPlan().round(1).checks()).isEqualTo(RUBRIC_CHECKS); // not the fake's "Sales conversation basics"
        assertThat(draft.roundPlan().round(2).owner()).isEqualTo(RoundOwner.HUMAN);
        assertThat(http.getForObject("/goals/" + id, String.class)).contains("rounds[3].checks").contains(RUBRIC_CHECKS);
    }

    @Test
    void newGoalsDefaultToThreeRounds() {
        long id = createGoal.create("Hire 2 SDRs, default rounds").id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);

        assertThat(goals.find(id).orElseThrow().plannedRounds()).isEqualTo(3);
        assertThat(profiles.findLatest(id).orElseThrow().roundPlan().size()).isEqualTo(3);
        assertThat(http.getForObject("/goals/new", String.class))
                .contains("name=\"plannedRounds\"").contains("value=\"3\"").contains("max=\"7\"");
    }

    @Test
    void newGoalFormAsksForTheRoundsAndRefusesMoreThanSeven() {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("rawText", "Hire 6 SDRs, eight rounds");
        form.add("plannedRounds", "8");

        assertThat(http.postForObject("/goals", form, String.class)).contains("Choose 3 to 7 interview rounds.");

        form.set("plannedRounds", "4");
        http.postForObject("/goals", form, String.class);
        long id = goals.findAll().stream().filter(g -> g.rawText().equals("Hire 6 SDRs, eight rounds"))
                .findFirst().orElseThrow().id();
        assertThat(goals.find(id).orElseThrow().plannedRounds()).isEqualTo(4);
    }

    @Test
    void recruiterCutsThePlanToThreeRoundsAndApproves() {
        long id = drafted("Hire 4 AEs, three rounds", 4);
        var form = form("AE", "4");
        GoalFlowTest.addRounds(form);
        form.add("action", "approve");
        form.add("approvedBy", "Alex Recruiter");

        String page = http.postForObject("/goals/" + id + "/profile", form, String.class);

        RoleProfile approved = profiles.findLatest(id).orElseThrow();
        assertThat(approved.isApproved()).isTrue();
        assertThat(approved.roundPlan().size()).isEqualTo(3);
        assertThat(approved.roundPlan().round(1).checks()).isEqualTo(RUBRIC_CHECKS);
        assertThat(page).contains("Interview rounds after screening").contains("Territory judgement and the hiring decision");
    }

    @Test
    void eightRoundsAreRefusedWithAClearMessage() {
        long id = drafted("Hire 2 AEs, too many rounds", 4);
        var form = form("AE", "2");
        form.add("rounds[0].name", "AI sales role-play");
        for (int i = 1; i <= 7; i++) {
            form.add("rounds[" + i + "].name", "Round " + i);
            form.add("rounds[" + i + "].ownerRole", "Sales manager");
            form.add("rounds[" + i + "].checks", "Something");
        }
        form.add("action", "save");

        String page = http.postForObject("/goals/" + id + "/profile", form, String.class);

        assertThat(page).contains("Plan 3 to 7 rounds (now 8).");
        assertThat(profiles.findLatest(id).orElseThrow().roundPlan().size()).isEqualTo(4); // draft unchanged
    }

    @Test
    void versionApprovedBeforeRoundPlansUsesTheDefaultAndIsNeverRewritten() {
        long id = drafted("Hire 3 SDRs, approved before round plans", 3);
        review.approve(id, "Alex Recruiter");
        // As V14 leaves the 8 profiles approved before it: round_plan NULL.
        jdbc.sql("UPDATE role_profile SET round_plan = NULL WHERE goal_id = :id").param("id", id).update();

        RoleProfile legacy = profiles.findLatest(id).orElseThrow();
        assertThat(legacy.roundPlan()).isNull();
        PlanInUse inUse = roundPlans.inUse(legacy);
        assertThat(inUse.source()).isEqualTo(PlanInUse.Source.DEFAULT);
        assertThat(inUse.plan().size()).isEqualTo(4);
        assertThat(inUse.plan().round(1).checks()).isEqualTo(RUBRIC_CHECKS);
        assertThat(http.getForObject("/goals/" + id, String.class)).contains("the default plan applies");

        // Reading it never writes the default back: the approved row stays as it was.
        assertThat(profiles.findLatest(id).orElseThrow().roundPlan()).isNull();

        // A new version starts from the default plan, now as its own editable plan.
        RoleProfile v2 = review.startNewVersion(id);
        assertThat(v2.roundPlan()).isEqualTo(inUse.plan());
        assertThat(roundPlans.inUse(v2).source()).isEqualTo(PlanInUse.Source.PROFILE);
    }

    private long drafted(String text, int rounds) {
        long id = createGoal.create(text, rounds).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        return id;
    }

    private static LinkedMultiValueMap<String, String> form(String role, String hires) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("role", role);
        form.add("targetHires", hires);
        form.add("criteria[0].name", "B2B sales");
        form.add("criteria[0].importance", "MUST");
        form.add("criteria[0].weight", "8");
        return form;
    }
}
