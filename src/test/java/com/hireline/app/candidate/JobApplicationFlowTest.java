package com.hireline.app.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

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
import com.hireline.RecordingEmailSender;
import com.hireline.app.email.SendDueEmails;
import com.hireline.app.InvalidInputException;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ManageApplications;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.email.OutgoingEmail;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.ResumeScoreRepository;

/** Step B: a candidate applies on the public job page, gets a thank-you email, and can delete their data. */
@HireLineIntegrationTest
class JobApplicationFlowTest {

    @Autowired CreateGoal createGoal;
    @Autowired ManageApplications applications;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired ResumeScoreRepository scores;
    @Autowired SendDueEmails sendDueEmails;
    @Autowired RecordingEmailSender sender;
    @Autowired JdbcClient jdbc;
    @Autowired TestRestTemplate http;

    @Test
    void applicationIsScreenedThankedAndCanBeDeleted() throws IOException {
        long goalId = goal("Hire 3 SDRs, job page", true);

        String thanks = apply(goalId, "Priya Sharma", "priya@example.com", true);
        assertThat(thanks).contains("Thank you for applying").contains("Sales Development Representative");

        Candidate candidate = candidates.findByGoal(goalId).getFirst();
        assertThat(candidate.source()).isEqualTo(CandidateSource.APPLIED);
        assertThat(candidate.email()).isEqualTo("priya@example.com");
        assertThat(jdbc.sql("SELECT actor || ': ' || reason FROM stage_event WHERE candidate_id = :id")
                .param("id", candidate.id()).query(String.class).single())
                .isEqualTo("CANDIDATE: Applied via job page");

        // Read and scored like an upload, but the typed name stays (the fake AI reads "Asha Verma").
        await().atMost(Duration.ofSeconds(10)).until(() ->
                candidates.find(candidate.id()).orElseThrow().aiFactsStatus() == AiFactsStatus.DONE);
        assertThat(candidates.find(candidate.id()).orElseThrow().name()).isEqualTo("Priya Sharma");
        assertThat(scores.find(candidate.id(), 1)).isPresent();

        sendDueEmails.sendDue();
        List<OutgoingEmail> sent = sender.sentTo("priya@example.com");
        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().subject()).isEqualTo("Thanks for applying: Sales Development Representative");
        String deleteLink = "/privacy/" + candidate.accessToken();
        assertThat(sent.getFirst().body()).contains("Hi Priya Sharma,").contains(deleteLink);

        // The candidate page shows the HTML version in a sandboxed frame, served only for this candidate's emails.
        long emailId = jdbc.sql("SELECT id FROM email_message WHERE candidate_id = :id").param("id", candidate.id())
                .query(Long.class).single();
        String preview = "/candidates/" + candidate.id() + "/emails/" + emailId + "/html";
        assertThat(http.getForObject("/candidates/" + candidate.id(), String.class)).contains(preview);
        var html = http.getForEntity(preview, String.class);
        assertThat(html.getBody()).contains("Hi Priya Sharma,").contains("HireLine").contains("href=\"");
        assertThat(html.getHeaders().getFirst("Content-Security-Policy")).startsWith("sandbox");
        assertThat(http.getForEntity("/candidates/" + (candidate.id() + 1000) + "/emails/" + emailId + "/html",
                String.class).getStatusCode().value()).isEqualTo(404);

        // Delete my data: confirm page, then everything goes, including the file.
        assertThat(http.getForObject(deleteLink, String.class)).contains("Priya Sharma").contains("Withdraw and delete");
        Path file = Path.of("target/test-uploads", candidate.resumeFile());
        assertThat(file).exists();
        assertThat(http.postForObject(deleteLink, null, String.class)).contains("your data is deleted");
        assertThat(candidates.find(candidate.id())).isEmpty();
        assertThat(file).doesNotExist();
        assertThat(http.getForObject(deleteLink, String.class)).contains("nothing to delete");
    }

    @Test
    void secondApplicationWithTheSameEmailIsQuietlyIgnored() throws IOException {
        long goalId = goal("Hire 3 SDRs, repeat", true);
        apply(goalId, "Ravi", "ravi@example.com", true);

        String again = apply(goalId, "Ravi M", "RAVI@example.com ", true);

        assertThat(again).contains("Thank you for applying"); // same answer: no hint about who applied
        assertThat(candidates.countByGoal(goalId)).isEqualTo(1);
    }

    /** A double click sends the form twice at once: both get the thanks page, one candidate is saved (review, 20 Dec). */
    @Test
    void theSameApplicationSentTwiceAtOnceIsSavedOnce() throws Exception {
        long goalId = goal("Hire 3 SDRs, double click", true);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<String>> sent = new java.util.ArrayList<>();
            for (int i = 0; i < 4; i++) {
                sent.add(pool.submit(() -> {
                    start.await();
                    return apply(goalId, "Twice", "twice@example.com", true);
                }));
            }
            start.countDown();
            for (var answer : sent) {
                assertThat(answer.get()).contains("Thank you for applying");
            }
        } finally {
            pool.shutdown();
        }
        assertThat(candidates.countByGoal(goalId)).isEqualTo(1);
    }

    @Test
    void formProblemsAreShownAndNothingIsSaved() throws IOException {
        long goalId = goal("Hire 3 SDRs, form", true);

        String page = apply(goalId, "Sam", "not-an-email", false);

        assertThat(page).contains("Enter a valid email address.").contains("Please agree to how we use your resume.")
                .contains("value=\"Sam\"");
        assertThat(candidates.countByGoal(goalId)).isZero();
    }

    @Test
    void jobPageShowsCriteriaNamesButNotWeightsAndClosesWithoutApproval() throws IOException {
        long open = goal("Hire 3 SDRs, open", true);
        String page = http.getForObject("/jobs/" + open, String.class);
        assertThat(page).contains("B2B sales experience").contains("Must have").doesNotContain("Weight")
                .doesNotContain("reason");

        long closed = goal("Hire 3 SDRs, closed", false);
        assertThat(http.getForObject("/jobs/" + closed, String.class)).contains("not accepting applications");
        assertThat(apply(closed, "Sam", "sam@example.com", true)).contains("not accepting applications");
        assertThat(candidates.countByGoal(closed)).isZero();
    }

    @Test
    void jobsListShowsOpenJobsOnlyAndGoalPageLinksToTheJob() {
        long open = goal("Hire 3 AEs, listed", true);
        long draft = goal("Hire 3 AEs, not listed", false);

        String list = http.getForObject("/jobs", String.class);
        assertThat(list).contains("href=\"/jobs/" + open + "\"").doesNotContain("href=\"/jobs/" + draft + "\"");

        assertThat(http.getForObject("/goals/" + open, String.class)).contains("Applications:")
                .contains("href=\"/jobs/" + open + "\"");
        assertThat(http.getForObject("/goals/" + draft, String.class)).doesNotContain("Applications:");
    }

    @Test
    void recruiterClosesAndReopensApplicationsWithoutTouchingTheDeadline() throws IOException {
        long goalId = goal("Hire 3 AEs, open and close", true);
        LocalDate deadline = goals.find(goalId).orElseThrow().deadline();

        applications.close(goalId, "Alex Recruiter");
        assertThat(http.getForObject("/jobs", String.class)).doesNotContain("href=\"/jobs/" + goalId + "\"");
        assertThat(apply(goalId, "Late", "late@example.com", true)).contains("not accepting applications");
        assertThat(http.getForObject("/goals/" + goalId, String.class)).contains("closed").contains("by recruiter")
                .contains("Reopen applications").contains("changed by Alex Recruiter");

        // The last day to apply passes: closed without anyone pressing a button.
        applications.open(goalId, LocalDate.now(), "Alex Recruiter");
        jdbc.sql("UPDATE hiring_goal SET applications_close_on = current_date - 1 WHERE id = :id").param("id", goalId).update();
        assertThat(http.getForObject("/jobs", String.class)).doesNotContain("href=\"/jobs/" + goalId + "\"");
        assertThat(http.getForObject("/goals/" + goalId, String.class)).contains("the last day to apply was");

        // Reopen with a new last day; a past date is refused.
        assertThatThrownBy(() -> applications.open(goalId, LocalDate.now().minusDays(1), "Alex Recruiter"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("today or a later date");
        applications.open(goalId, LocalDate.now().plusDays(14), "Alex Recruiter");
        assertThat(http.getForObject("/jobs", String.class)).contains("href=\"/jobs/" + goalId + "\"");
        assertThat(apply(goalId, "On time", "ontime@example.com", true)).contains("Thank you for applying");

        assertThat(goals.find(goalId).orElseThrow().deadline()).isEqualTo(deadline); // the goal itself never moved
    }

    @Test
    void openOrCloseNeedsAName() {
        long goalId = goal("Hire 3 AEs, name needed", true);
        var form = new LinkedMultiValueMap<String, String>();
        form.add("action", "close");
        assertThat(http.postForObject("/goals/" + goalId + "/applications", form, String.class)).contains("Enter your name.");
        assertThat(goals.find(goalId).orElseThrow().applications().open()).isTrue();
    }

    private long goal(String text, boolean approve) {
        long id = createGoal.create(text).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        if (approve) {
            review.approve(id, "Alex Recruiter");
        }
        return id;
    }

    /** Posts the job page form like a browser; the client follows the redirect to the thank-you page. */
    private String apply(long goalId, String name, String email, boolean consent) throws IOException {
        byte[] resume = new ClassPathResource("resumes/asha-verma.txt").getContentAsByteArray();
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("name", name);
        form.add("email", email);
        if (consent) {
            form.add("consent", "true");
        }
        form.add("resume", new ByteArrayResource(resume) {
            @Override
            public String getFilename() {
                return "my-cv.txt";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return http.postForObject("/jobs/" + goalId, new HttpEntity<>(form, headers), String.class);
    }
}
