package com.hireline.app.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.Importance;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

/**
 * Phase 6: the forecast, the "lower the bar" suggestion and the hours estimate on a real goal, through the
 * same use cases the dashboard (and later the agent) calls. The fake AI drafts the SDR profile: three
 * must-haves (weights 9, 8, 7) and three nice-to-haves (7, 5, 4), 3 rounds, target 20.
 */
@HireLineIntegrationTest
class DashboardFlowTest {

    static final String OUTBOUND = "Outbound prospecting (cold calls, cold email)";

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired RoleProfileRepository profiles;
    @Autowired CandidateRepository candidates;
    @Autowired ResumeFactRepository facts;
    @Autowired MoveStage moveStage;
    @Autowired PipelineForecast pipeline;
    @Autowired BarRelaxation barRelaxation;
    @Autowired HoursSaved hoursSaved;
    @Autowired DropReport drops;
    @Autowired com.hireline.app.candidate.ScreenCandidate screener;
    @Autowired com.hireline.core.port.ResumeScoreRepository scores;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;

    @Test
    void shortGoalGetsAForecastASuggestionAndADraftNeverApproved() {
        long goal = approvedGoal();
        List<Long> all = List.of(
                candidate(goal, Match.YES),               // meets the bar: 31/40 = 77.5
                candidate(goal, Match.PARTIAL),           // 80 but outbound only partial
                candidate(goal, Match.PARTIAL),
                candidate(goal, Match.PARTIAL),
                candidate(goal, Match.PARTIAL));
        long rejected = all.getLast();
        moveStage.move(rejected, Stage.APPLIED, Stage.REJECTED, "Outbound too thin", null);
        // Scored against v1, as screening does for every read resume (from saved facts: no AI).
        all.forEach(screener::screenInBackground);
        await().atMost(Duration.ofSeconds(10)).until(() -> all.stream().allMatch(id -> scores.find(id, 1).isPresent()));

        // All rates assumed (no step has 10 decisions): screened to hire = .9 × .5 × .6 × .6 × .8
        var f = pipeline.forecast(goal).orElseThrow().forecast();
        assertThat(f.row(Stage.SCREENED).rateToHire()).isCloseTo(0.1296, within(1e-9));
        assertThat(f.expectedHires()).isCloseTo(4 * 0.0648, within(1e-9));
        assertThat(f.shortBy()).isEqualTo(20);

        // 4 people × .1296 = .52 hires: just over the 0.5 cut-off (min-suggestion-hires)
        assertThat(barRelaxation.suggest(goal)).singleElement().satisfies(s -> {
            assertThat(s.criterion()).isEqualTo(OUTBOUND);
            assertThat(s.addedPeople()).isEqualTo(4);
            assertThat(s.fromRejected()).isEqualTo(1);
            assertThat(s.addedHires()).isCloseTo(4 * 0.1296, within(1e-9));
        });
        assertThat(hoursSaved.estimate(goal).hours()).isEqualTo(0.5); // 5 resumes × 6 min

        String page = http.getForObject("/dashboard?goal=" + goal, String.class);
        assertThat(page).contains("data-testid=\"gap-alert\"").contains("Next: you&#39;re short by about 20 hires.")
                .contains("Round 2: Deal review").contains("about\n        <span>0.5</span> hours (estimate)")
                .contains("Early estimate, based on assumed rates for 6 of 6 steps.");

        // "Draft this change": a new, unapproved version with the must-have relaxed; v1 stays as approved.
        http.postForObject("/dashboard/relax?goal=" + goal + "&criterion=" + OUTBOUND, null, String.class);
        var latest = profiles.findLatest(goal).orElseThrow();
        assertThat(latest.version()).isEqualTo(2);
        assertThat(latest.isApproved()).isFalse();
        assertThat(latest.criteria()).filteredOn(c -> c.name().equals(OUTBOUND))
                .singleElement().extracting(c -> c.importance()).isEqualTo(Importance.NICE);
        assertThat(profiles.findLatestApproved(goal).orElseThrow().version()).isEqualTo(1);
        // Code review: the AI interview skill from that criterion is relaxed with it, so round 1 does not
        // keep rejecting on it.
        assertThat(latest.interviewSpec().skills()).filteredOn(skill -> OUTBOUND.equals(skill.fromCriterion()))
                .singleElement().extracting(skill -> skill.importance()).isEqualTo(Importance.NICE);

        // Item 17: before approving, the goal page names who the draft moves across the bar, from saved facts.
        String goalPage = http.getForObject("/goals/" + goal, String.class);
        assertThat(goalPage).contains("data-testid=\"draft-impact\"").contains("4 more people meet the bar")
                .contains("(rejected: stays rejected unless you undo it)");
        assertThat(goalPage.split("data-testid=\"impact-gained\"", -1)).hasSize(5); // 4 names

        // After approval, "What changed in v2" lists who now meets every must-have, with old and new rank.
        review.approve(goal, "Alex Recruiter");
        await().atMost(Duration.ofSeconds(10)).until(() ->
                http.getForObject("/goals/" + goal, String.class).contains("What changed in v2: 4 now meet every must-have"));
        assertThat(http.getForObject("/goals/" + goal, String.class).split("data-testid=\"version-change-row\"", -1)).hasSize(5);
        // Code review: someone who applies later, scored against v2 only, was not moved by the change.
        long later = candidate(goal, Match.YES);
        screener.screenInBackground(later);
        await().atMost(Duration.ofSeconds(10)).until(() -> scores.find(later, 2).isPresent());
        assertThat(http.getForObject("/goals/" + goal, String.class)).contains("What changed in v2: 4 now meet every must-have");
    }

    /** Item 20: the step that loses the most people, the most common reason there, and the fix it points to. */
    @Test
    void theBiggestDropNamesTheStepTheReasonAndAFix() {
        long goal = approvedGoal();
        for (int i = 0; i < 3; i++) {
            long id = candidate(goal, Match.PARTIAL);
            moveStage.move(id, Stage.APPLIED, Stage.REJECTED, "Outbound too thin", null);
        }
        DropReport.Card card = drops.forGoal(goal).orElseThrow();
        assertThat(card.where()).isEqualTo("Applied → Screened");
        assertThat(card.rate()).isZero();
        assertThat(card.why()).isEqualTo("3 of 3 rejected here missed \"" + OUTBOUND + "\".");
        // Code review: relaxing it is offered only as "lower the bar" offers it; 3 x .1296 = .39 hires is under 0.5.
        assertThat(card.fixKind()).isEqualTo(DropReport.FixKind.MORE_APPLICANTS);

        candidate(goal, Match.PARTIAL);
        candidate(goal, Match.PARTIAL);                   // 5 x .1296 = .65 hires: now worth offering
        card = drops.forGoal(goal).orElseThrow();
        assertThat(card.fixKind()).isEqualTo(DropReport.FixKind.RELAX);
        assertThat(card.criterion()).isEqualTo(OUTBOUND);

        String page = http.getForObject("/dashboard?goal=" + goal, String.class);
        assertThat(page).contains("data-testid=\"biggest-drop\"").contains("data-testid=\"drop-relax\"")
                .contains("0 hired, about 0–1 more expected from people already in the pipeline, so about 20 short of 20");
        assertThat(drops.forGoal(approvedGoal())).isEmpty(); // no decisions yet: nothing to say
    }

    /** Code review: relaxing goes through the same rules and guards as an edit on the goal page. */
    @Test
    void relaxingKeepsTheProfileRulesAndWaitsForARedraft() {
        long goal = approvedGoal();
        review.relaxMustHave(goal, OUTBOUND);

        // The interview keeps its must-have communication skill, so B2B can be relaxed too; the last must-have
        // criterion cannot. (A spec left with no must-have skill is covered in MustHaveRelaxationTest.)
        review.relaxMustHave(goal, "B2B sales experience");
        assertThatThrownBy(() -> review.relaxMustHave(goal, "Full-cycle sales (closing deals)"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("cannot be relaxed");
        // Already relaxed in the draft: a second click is refused, not applied twice.
        assertThatThrownBy(() -> review.relaxMustHave(goal, OUTBOUND)).isInstanceOf(InvalidInputException.class);

        jdbc.sql("UPDATE hiring_goal SET ai_draft_status = 'DRAFTING' WHERE id = :id").param("id", goal).update();
        assertThatThrownBy(() -> review.relaxMustHave(goal, "Full-cycle sales (closing deals)"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("redrafting");
    }

    /** Code review: a must-have that is only unknown (resume not fully read) is no reason to lower the bar. */
    @Test
    void aHalfReadResumeIsLeftOutOfTheSuggestions() {
        long goal = approvedGoal();
        for (int i = 0; i < 4; i++) {
            candidate(goal, Match.PARTIAL);
        }
        long halfRead = candidate(goal, Match.PARTIAL);
        jdbc.sql("UPDATE candidate SET ai_facts_status = 'EXTRACTING' WHERE id = :id").param("id", halfRead).update();

        assertThat(barRelaxation.suggest(goal)).singleElement().extracting(BarRelaxation.Suggestion::addedPeople)
                .isEqualTo(4);
    }

    /** A suggestion worth under half a hire (min-suggestion-hires) would not change the forecast: not offered. */
    @Test
    void aSuggestionWorthUnderHalfAHireIsNotOffered() {
        long goal = approvedGoal();
        for (int i = 0; i < 3; i++) {
            candidate(goal, Match.PARTIAL);                // 3 × .1296 = .39 hires
        }

        assertThat(barRelaxation.suggest(goal)).isEmpty();
        assertThat(http.getForObject("/dashboard?goal=" + goal, String.class))
                .doesNotContain("data-testid=\"suggestion\"").contains("To close the gap, add about");
    }

    @Test
    void aGoalWithoutAnApprovedProfileHasNoForecastYet() {
        long goal = createGoal.create("Hire 4 SDRs, dashboard draft test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(goal).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);

        assertThat(pipeline.forecast(goal)).isEmpty();
        assertThat(barRelaxation.suggest(goal)).isEmpty();
        assertThat(http.getForObject("/dashboard?goal=" + goal, String.class))
                .contains("Next: approve this goal&#39;s role profile.");
    }

    private long approvedGoal() {
        long id = createGoal.create("Hire 20 SDRs, dashboard test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(id, "Alex Recruiter");
        return id;
    }

    /** Every must-have YES except outbound ({@code outbound}); quota and SaaS YES; CRM NO. All quotes verified. */
    private long candidate(long goal, Match outbound) {
        long id = candidates.create(goal, "Dash Candidate", null, "f", "text").id();
        facts.addMissing(id, List.of(
                fact("B2B sales experience", Match.YES),
                fact(OUTBOUND, outbound),
                fact("Full-cycle sales (closing deals)", Match.YES),
                fact("Track record against a quota", Match.YES),
                fact("SaaS product knowledge", outbound == Match.YES ? Match.NO : Match.YES),
                fact("CRM tools (Salesforce, HubSpot)", Match.NO)));
        candidates.markFactsDone(id, "Dash Candidate");
        return id;
    }

    private static ResumeFact fact(String criterion, Match match) {
        return new ResumeFact(criterion, match, "v", match == Match.NO ? null : "a quote", true, "v1", "fake");
    }
}
