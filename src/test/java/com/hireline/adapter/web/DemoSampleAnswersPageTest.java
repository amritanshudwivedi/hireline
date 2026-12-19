package com.hireline.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.util.HtmlUtils;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InterviewSession;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.core.candidate.Stage;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.interview.Interview;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewRepository;

/** The demo's sample-answer links on the interview page (demo profile: its own context and database). */
@HireLineIntegrationTest
@ActiveProfiles("demo")
class DemoSampleAnswersPageTest {

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired MoveStage moveStage;
    @Autowired InviteToInterview invite;
    @Autowired InterviewSession session;
    @Autowired InterviewRepository interviews;
    @Autowired DemoSampleAnswers samples;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;

    @Test
    void aSampleFillsTheBoxForThePartOfTheCallAndSendsNothing() {
        Interview interview = started("Hire 5 SDRs, samples", "sample.sales@example.com");
        String page = page(interview.token(), "");
        assertThat(page).contains("data-testid=\"sample-good\"").contains("data-testid=\"sample-bad\"");

        String good = samples.answer(interviews.find(interview.id()).orElseThrow(), "good").orElseThrow().text();
        // The fake AI writes no samples, so the page says the fixed one was used.
        assertThat(page(interview.token(), "?sample=good")).contains(HtmlUtils.htmlEscape(good))
                .contains("data-testid=\"sample-source\"").contains("fixed sample");
        assertThat(interviews.find(interview.id()).orElseThrow().candidateTurns()).isZero(); // filled, not sent

        // Code review: while a reply is on its way the part is not known yet, so no links and no sample.
        jdbc.sql("UPDATE interview SET awaiting_buyer = true WHERE id = :id").param("id", interview.id()).update();
        assertThat(page(interview.token(), "?sample=good")).doesNotContain("sample-good")
                .containsPattern("<textarea[^>]*></textarea>");
        jdbc.sql("UPDATE interview SET awaiting_buyer = false WHERE id = :id").param("id", interview.id()).update();

        session.send(interview.token(), good);
        await().atMost(Duration.ofSeconds(10)).until(() -> !interviews.find(interview.id()).orElseThrow().awaitingBuyer());
        String next = samples.answer(interviews.find(interview.id()).orElseThrow(), "good").orElseThrow().text();
        assertThat(next).isNotEqualTo(good); // the AI moved on to the next part, and so does the sample
        assertThat(page(interview.token(), "?sample=good")).contains(HtmlUtils.htmlEscape(next));
    }

    @Test
    void aNonSalesInterviewGetsNoSamples() {
        Interview interview = started("Hire 2 senior backend engineers, samples", "sample.backend@example.com");
        String page = page(interview.token(), "?sample=good");
        assertThat(page).contains("data-testid=\"interview-message\"").doesNotContain("sample-good");
        assertThat(page).containsPattern("<textarea[^>]*></textarea>");
    }

    private Interview started(String goalText, String email) {
        long goalId = createGoal.create(goalText).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(goalId).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(goalId, "Alex Recruiter");
        long id = candidates.create(goalId, "Sample Candidate", email, "f", "text").id();
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        Interview interview = invite.invite(id);
        var form = new LinkedMultiValueMap<String, String>();
        form.add("consent", "true");
        http.postForObject("/interview/" + interview.token() + "/start", form, String.class);
        return interviews.find(interview.id()).orElseThrow();
    }

    private String page(String token, String query) {
        return http.getForObject("/interview/" + token + query, String.class);
    }
}
