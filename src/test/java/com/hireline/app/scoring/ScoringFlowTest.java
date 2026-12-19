package com.hireline.app.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.candidate.UploadResumes;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.DefaultRoundPlan;
import com.hireline.core.profile.Importance;
import com.hireline.core.profile.ProfileDraft;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.scoring.RankedCandidate;
import com.hireline.core.scoring.ResumeScore;

/** Phase 3b: code scores from saved facts; a new profile version re-scores with AI only for new criteria. */
@HireLineIntegrationTest
class ScoringFlowTest {

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired UploadResumes uploadResumes;
    @Autowired GoalRepository goals;
    @Autowired RoleProfileRepository profiles;
    @Autowired CandidateRepository candidates;
    @Autowired ResumeFactRepository facts;
    @Autowired ResumeScoreRepository scores;
    @Autowired JdbcClient jdbc;
    @Autowired TestRestTemplate http;

    @Test
    void uploadIsScoredThenNewVersionsRescoreWithAiOnlyForNewCriteria() throws IOException {
        long goalId = approvedGoal("Hire 20 SDRs for scoring");
        long candidateId = uploadSample(goalId);

        // v1, fake profile + fake reading: B2B 9 + outbound 8 + full-cycle 7×½ + quota 7 + SaaS 0 (quote not found) + CRM 4
        ResumeScore v1 = awaitScore(candidateId, 1);
        assertThat(v1.score()).isEqualTo(78.8); // 31.5 / 40
        assertThat(v1.mustHavesMet()).isFalse();
        assertThat(v1.missingMustHaves()).containsExactly("Full-cycle sales (closing deals)"); // PARTIAL

        // v2: the recruiter only changes must/nice and a weight → re-score from saved facts, no AI call.
        long cacheRowsBefore = cacheRows();
        approveNewVersion(goalId, criteria -> {
            criteria.set(2, new Criterion("Full-cycle sales (closing deals)", Importance.NICE, 7, ""));
            criteria.set(5, new Criterion("CRM tools (Salesforce, HubSpot)", Importance.NICE, 8, ""));
        });
        ResumeScore v2 = awaitScore(candidateId, 2);
        assertThat(v2.mustHavesMet()).isTrue();
        assertThat(v2.score()).isEqualTo(80.7); // 35.5 / 44: CRM now weighs 8, full-cycle is nice-to-have
        assertThat(cacheRows()).isEqualTo(cacheRowsBefore);
        assertThat(facts.findByCandidate(candidateId)).hasSize(6);

        // v3: a new criterion → the AI reads the resume for that criterion only.
        approveNewVersion(goalId, criteria -> criteria.add(new Criterion("Fintech experience", Importance.NICE, 5, "")));
        ResumeScore v3 = awaitScore(candidateId, 3);
        assertThat(facts.findByCandidate(candidateId)).hasSize(7);
        assertThat(cacheRows()).isEqualTo(cacheRowsBefore + 1);
        assertThat(v3.lines()).hasSize(7);

        // Older versions' scores stay, so a past ranking can be explained.
        assertThat(scores.find(candidateId, 1)).contains(v1);
    }

    /** A critical-to-hire item is never read from the resume and never scored; the pages say where it is checked. */
    @Test
    void criticalToHireIsCheckedInAnInterviewRoundNotTheResume() throws IOException {
        long goalId = approvedGoal("Hire 20 SDRs, critical-to-hire " + System.nanoTime());
        long candidateId = uploadSample(goalId);
        ResumeScore v1 = awaitScore(candidateId, 1);

        long cacheRowsBefore = cacheRows();
        approveNewVersion(goalId, criteria -> criteria.add(new Criterion("Fluent Hindi", Importance.CRITICAL, 5, "")));
        ResumeScore v2 = awaitScore(candidateId, 2);

        assertThat(cacheRows()).isEqualTo(cacheRowsBefore); // the AI was not asked about it
        assertThat(facts.findByCandidate(candidateId)).hasSize(6);
        assertThat(v2.score()).isEqualTo(v1.score());
        assertThat(v2.missingMustHaves()).isEqualTo(v1.missingMustHaves());
        assertThat(http.getForObject("/candidates/" + candidateId, String.class)).contains("Checked in interview");
        // The default plan's AI interview has no skill from it, so the first human round checks it.
        assertThat(http.getForObject("/goals/" + goalId, String.class)).contains("Critical-to-hire: Fluent Hindi");
    }

    @Test
    void rankingPutsMustHavesFirstThenScoreAndPagesInTheDatabase() {
        long goalId = approvedGoal("Hire 4 SDRs for ranking");
        long highButMissing = scored(goalId, "High score, missing must-have", 95.0, false);
        long lowWithAll = scored(goalId, "Low score, all must-haves", 40.0, true);
        long highWithAll = scored(goalId, "High score, all must-haves", 90.0, true);
        long notScored = candidates.create(goalId, "Still reading", null, "f", "text").id();

        List<Long> all = ids(candidates.findRanked(goalId, 1, 10, 0));
        assertThat(all).containsExactly(highWithAll, lowWithAll, highButMissing, notScored);
        assertThat(ids(candidates.findRanked(goalId, 1, 2, 2))).containsExactly(highButMissing, notScored);
        assertThat(candidates.countByGoal(goalId)).isEqualTo(4);
        // Scores against another version do not leak into this ranking.
        assertThat(candidates.findRanked(goalId, 2, 10, 0)).allMatch(row -> row.score() == null);
    }

    @Test
    void pagesShowRankScoreAndBreakdown() throws IOException {
        long goalId = approvedGoal("Hire 5 SDRs for the pages");
        long candidateId = uploadSample(goalId);
        awaitScore(candidateId, 1);

        String goalPage = http.getForObject("/goals/" + goalId + "?view=list", String.class);
        assertThat(goalPage).contains("78.8").contains("✗ 1 missing").contains("Ranked against approved profile v<span>1</span>");
        assertThat(http.getForObject("/goals/" + goalId + "?view=list&page=99", String.class)).contains("78.8"); // clamped
        // The default view is the read-only board: a card per candidate in its stage column, no move buttons.
        String board = http.getForObject("/goals/" + goalId, String.class);
        assertThat(board).contains("data-testid=\"board\"").contains("data-testid=\"board-card\"").contains("78.8")
                .doesNotContain("data-testid=\"candidate-row\"");

        String candidatePage = http.getForObject("/candidates/" + candidateId, String.class);
        assertThat(candidatePage)
                .contains("score <b>78.8</b>")
                .contains("Next: missing must-have (Full-cycle sales (closing deals)). Screen anyway, or reject with a reason.")
                .contains("Missing must-haves: <span>Full-cycle sales (closing deals)</span>")
                .contains("Quote not found in resume, so not counted")
                .contains("31.5");

        // Until a score exists for the latest approved version (a re-score running, or failed), the facts and
        // their quotes stay visible: the evidence must never disappear.
        jdbc.sql("DELETE FROM resume_score WHERE candidate_id = :id").param("id", candidateId).update();
        assertThat(http.getForObject("/candidates/" + candidateId, String.class))
                .contains("data-testid=\"not-scored\"").contains("⚠ not found in resume, so not counted")
                .doesNotContain("31.5");
    }

    // --- helpers ---

    private long approvedGoal(String text) {
        long id = createGoal.create(text).id();
        await().atMost(Duration.ofSeconds(10))
                .until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(id, "Alex Recruiter");
        return id;
    }

    private void approveNewVersion(long goalId, java.util.function.Consumer<List<Criterion>> change) {
        RoleProfile draft = review.startNewVersion(goalId);
        List<Criterion> criteria = new ArrayList<>(draft.criteria());
        change.accept(criteria);
        HiringGoal goal = goals.find(goalId).orElseThrow();
        review.saveDraft(goalId, new ProfileDraft(goal.role(), goal.targetHires(), goal.deadline(), criteria, DefaultRoundPlan.PLAN));
        review.approve(goalId, "Alex Recruiter");
    }

    private long uploadSample(long goalId) throws IOException {
        byte[] resume = new ClassPathResource("resumes/asha-verma.txt").getContentAsByteArray();
        uploadResumes.upload(goalId, List.of(new UploadResumes.ResumeFile("asha-verma.txt", resume)));
        return candidates.findByGoal(goalId).getFirst().id();
    }

    private ResumeScore awaitScore(long candidateId, int version) {
        await().atMost(Duration.ofSeconds(10)).until(() ->
                scores.find(candidateId, version).isPresent()
                        && candidates.find(candidateId).map(Candidate::aiFactsStatus).orElseThrow() == AiFactsStatus.DONE);
        return scores.find(candidateId, version).orElseThrow();
    }

    private long scored(long goalId, String name, double score, boolean mustHavesMet) {
        long id = candidates.create(goalId, name, null, "f", "text").id();
        scores.save(id, 1, new ResumeScore(score, mustHavesMet, List.of()));
        return id;
    }

    private long cacheRows() {
        return jdbc.sql("SELECT count(*) FROM llm_cache").query(Long.class).single();
    }

    private static List<Long> ids(List<RankedCandidate> rows) {
        return rows.stream().map(row -> row.candidate().id()).toList();
    }
}
