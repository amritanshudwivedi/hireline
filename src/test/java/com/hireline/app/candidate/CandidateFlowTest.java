package com.hireline.app.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

/** Phase 3a end to end: upload → Tika text → background AI reading (FakeLlmClient) → quotes checked. */
@HireLineIntegrationTest
class CandidateFlowTest {

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired UploadResumes uploadResumes;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired ResumeFactRepository facts;
    @Autowired JdbcClient jdbc;
    @Autowired TestRestTemplate http;

    @Test
    void uploadedResumeIsReadAndEveryQuoteChecked() throws IOException {
        long goalId = approvedGoal("Hire 20 SDRs");

        var result = uploadResumes.upload(goalId, List.of(sampleResume()));

        assertThat(result.uploaded()).isEqualTo(1);
        Candidate applied = candidates.findByGoal(goalId).getFirst();
        assertThat(applied.stage()).isEqualTo(Stage.APPLIED);
        assertThat(applied.email()).isEqualTo("asha.verma@example.com"); // found by code, not the AI
        assertThat(jdbc.sql("SELECT from_stage, to_stage, actor, reason FROM stage_event WHERE candidate_id = :id")
                .param("id", applied.id()).query().singleRow())
                .containsEntry("to_stage", "APPLIED").containsEntry("actor", "RECRUITER")
                .containsEntry("reason", "Resume uploaded").containsEntry("from_stage", null);

        Candidate read = awaitRead(applied.id());
        assertThat(read.name()).isEqualTo("Asha Verma");

        Map<String, ResumeFact> byCriterion = facts.findByCandidate(read.id()).stream()
                .collect(Collectors.toMap(ResumeFact::criterion, f -> f));
        assertThat(byCriterion).hasSize(6);
        assertThat(byCriterion.get("B2B sales experience").quoteVerified()).isTrue();
        assertThat(byCriterion.get("Full-cycle sales (closing deals)").match()).isEqualTo(Match.PARTIAL);
        // The canned answer claims a quote that is not in the resume: it must not be trusted.
        ResumeFact invented = byCriterion.get("SaaS product knowledge");
        assertThat(invented.match()).isEqualTo(Match.YES);
        assertThat(invented.quoteVerified()).isFalse();
        assertThat(invented.isTrusted()).isFalse();
        assertThat(invented.model()).isEqualTo("fake");
        assertThat(invented.promptVersion()).isEqualTo("v1");
    }

    @Test
    void resumesNeedAnApprovedProfile() {
        long goalId = createGoal.create("Hire 3 SDRs, not approved yet").id();
        awaitDrafted(goalId);

        assertThatThrownBy(() -> uploadResumes.upload(goalId, List.of(sampleResumeUnchecked())))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Approve the role profile");
    }

    @Test
    void unreadableFilesAreReportedAndTheRestStillUploaded() throws IOException {
        long goalId = approvedGoal("Hire 2 SDRs");

        var result = uploadResumes.upload(goalId, List.of(
                sampleResume(),
                new UploadResumes.ResumeFile("photo.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'}),
                new UploadResumes.ResumeFile("empty.txt", "   ".getBytes(StandardCharsets.UTF_8))));

        assertThat(result.uploaded()).isEqualTo(1);
        assertThat(result.problems()).hasSize(2)
                .anySatisfy(p -> assertThat(p).startsWith("photo.png"))
                .anySatisfy(p -> assertThat(p).startsWith("empty.txt"));
    }

    @Test
    void uploadThroughThePageThenSeeTheEvidence() throws IOException {
        long goalId = approvedGoal("Hire 8 SDRs");

        var form = new LinkedMultiValueMap<String, Object>();
        form.add("files", new ByteArrayResource(sampleResume().content()) {
            @Override
            public String getFilename() {
                return "asha-verma.txt";
            }
        });
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        // The client follows the redirect back to the goal page. It keeps no cookies, so the
        // one-time "uploaded" message (a flash attribute) is not checked here; the list is.
        String goalPage = http.postForObject("/goals/" + goalId + "/candidates", new HttpEntity<>(form, headers), String.class);

        long candidateId = candidates.findByGoal(goalId).getFirst().id();
        assertThat(goalPage).contains("/candidates/" + candidateId);
        awaitRead(candidateId);

        // The goal page refreshes just the list; once reading is done the "reading…" badge goes and it stops asking.
        String list = http.getForObject("/goals/" + goalId + "/candidates", String.class);
        assertThat(list).startsWith("<div id=\"candidate-list\"").doesNotContain("<html")
                .contains("Asha Verma").doesNotContain("data-testid=\"reading\"").contains("data-reading=\"false\"");
        String candidatePage = http.getForObject("/candidates/" + candidateId, String.class);
        assertThat(candidatePage)
                .contains("Asha Verma")
                .contains("Booked 45 qualified meetings per quarter")
                .contains("✓ found in resume")
                .contains("not found in resume, so not counted");
    }

    @Test
    void fileNameIsThePlaceholderName() {
        assertThat(UploadResumes.nameFromFile("asha_verma-cv.pdf")).isEqualTo("asha verma cv");
        assertThat(UploadResumes.nameFromFile(".pdf")).isEqualTo("Unnamed candidate");
    }

    private long approvedGoal(String text) {
        long id = createGoal.create(text).id();
        awaitDrafted(id);
        review.approve(id, "Alex Recruiter");
        return id;
    }

    private void awaitDrafted(long goalId) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> goals.find(goalId).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
    }

    private Candidate awaitRead(long candidateId) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> candidates.find(candidateId).orElseThrow().aiFactsStatus() == AiFactsStatus.DONE);
        return candidates.find(candidateId).orElseThrow();
    }

    private static UploadResumes.ResumeFile sampleResume() throws IOException {
        return new UploadResumes.ResumeFile("asha-verma.txt",
                new ClassPathResource("resumes/asha-verma.txt").getContentAsByteArray());
    }

    private static UploadResumes.ResumeFile sampleResumeUnchecked() {
        try {
            return sampleResume();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
