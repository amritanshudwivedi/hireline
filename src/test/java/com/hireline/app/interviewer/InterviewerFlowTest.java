package com.hireline.app.interviewer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.app.scheduling.BookInterview;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.port.StageEventRepository;

/**
 * The interviewer as an actor: their page lists the candidates in their rounds with the resume (never the AI's
 * results), they hear by email when a candidate books, and their verdict (with an optional transcript the AI
 * summarizes) becomes the round's feedback.
 */
@HireLineIntegrationTest
class InterviewerFlowTest {

    static final String TRANSCRIPT = """
            Interviewer: I have five minutes. What is this about?
            Candidate: Before I explain anything, how do patients book appointments today?
            Interviewer: Sounds expensive.
            Candidate: Rather than a discount, we could start with a two week pilot on one calendar.
            Candidate: Sure, I will send you some details today.
            """;

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired StageEventRepository events;
    @Autowired InterviewerRepository interviewers;
    @Autowired MoveStage moveStage;
    @Autowired InviteToInterview invite;
    @Autowired BookInterview bookInterview;
    @Autowired BookingRepository bookings;
    @Autowired EmailOutbox outbox;
    @Autowired SendRoundFeedback send;
    @Autowired com.hireline.app.candidate.SaveRoundFeedback saveFeedback;
    @Autowired RoundFeedbackRepository feedback;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;

    @Test
    void theInterviewerSeesTheirRoundsWithTheResumeAndHearsWhenTheCandidateBooks() {
        long id = inRoundTwo("iv.page@example.com", "Kavya Menon");
        Interviewer kavya = interviewer("Kavya Menon");
        Interviewer rohan = interviewer("Rohan Kapoor");
        assertThat(kavya.email()).isEqualTo("kavya.menon@example.com");
        assertThat(kavya.accessToken()).hasSizeGreaterThanOrEqualTo(32).isNotEqualTo(rohan.accessToken());

        String page = http.getForObject("/interviewer/" + kavya.accessToken() + "?c=" + id, String.class);
        assertThat(page).contains("id=\"c" + id + "\"").contains("Interviewer Page Candidate")
                .contains("Sold software to clinics for three years") // the resume, to prepare
                .contains("Not booked yet").doesNotContain("Score").doesNotContain("recommend");
        assertThat(http.getForObject("/interviewer/" + rohan.accessToken() + "?c=" + id, String.class))
                .doesNotContain("data-candidate=\"" + id + "\"");
        assertThat(http.getForEntity("/interviewer/not-a-real-token", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        // An inactive interviewer's link opens nothing (they may have left).
        String inactive = jdbc.sql("SELECT access_token FROM interviewer WHERE NOT active LIMIT 1").query(String.class).single();
        assertThat(http.getForEntity("/interviewer/" + inactive, String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        var link = bookings.findByCandidate(id).getFirst();
        var slot = bookInterview.open(link.token()).orElseThrow().free().getFirst();
        bookInterview.book(link.token(), slot.start());
        EmailMessage toInterviewer = email(id, EmailKind.INTERVIEWER_BOOKING);
        assertThat(toInterviewer.toAddress()).isEqualTo("kavya.menon@example.com");
        assertThat(toInterviewer.forStage()).isEqualTo(Stage.ROUND_2);
        assertThat(toInterviewer.body()).contains("Interviewer Page Candidate")
                .contains("/interviewer/" + kavya.accessToken() + "?c=" + id) // opens this candidate's details
                .doesNotContain("/privacy/");
        assertThat(http.getForObject("/interviewer/" + kavya.accessToken() + "?c=" + id, String.class)).contains("Booked: ");
        assertThat(http.getForObject("/interviewers", String.class)).contains("kavya.menon@example.com")
                .contains("/interviewer/" + kavya.accessToken());
    }

    @Test
    void theVerdictIsTheInterviewersAndTheAiSummarizesTheTranscriptWithCheckedQuotes() {
        long id = inRoundTwo("iv.verdict@example.com", "Kavya Menon");
        String token = interviewer("Kavya Menon").accessToken();

        // The verdict is required; another interviewer cannot send feedback on this round.
        assertThatThrownBy(() -> send.send(token, id, Stage.ROUND_2, null, "notes", null))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Choose your verdict");
        assertThatThrownBy(() -> send.send(interviewer("Rohan Kapoor").accessToken(), id, Stage.ROUND_2,
                HireVerdict.STRONG_HIRE, null, null)).isInstanceOf(InvalidInputException.class);

        var form = new LinkedMultiValueMap<String, String>();
        form.add("candidateId", String.valueOf(id));
        form.add("round", "ROUND_2");
        form.add("verdict", "STRONG_HIRE");
        form.add("notes", "Calm under the price push-back.");
        form.add("transcript", TRANSCRIPT);
        http.postForEntity("/interviewer/" + token + "/feedback", form, String.class);

        RoundFeedback sent = await().atMost(Duration.ofSeconds(10)).until(() -> feedback.findByCandidate(id).getFirst(),
                f -> f.summaryStatus() == RoundFeedback.SummaryStatus.DONE);
        assertThat(sent.source()).isEqualTo(RoundFeedback.Source.INTERVIEWER);
        assertThat(sent.verdict()).isEqualTo(HireVerdict.STRONG_HIRE);
        assertThat(sent.interviewerId()).isEqualTo(interviewer("Kavya Menon").id());
        assertThat(sent.promptVersion()).isEqualTo("v1");
        assertThat(sent.summary().strengths()).hasSize(2).allMatch(p -> p.quoteVerified());
        assertThat(sent.summary().flagged()).isFalse();
        // The recruiter is told at once: who, which round, the verdict, and a link; the notes stay on the page.
        EmailMessage toRecruiter = email(id, EmailKind.INTERVIEWER_VERDICT);
        assertThat(toRecruiter.toAddress()).isEqualTo("recruiter@example.com");
        assertThat(toRecruiter.subject()).startsWith("Strong hire: ");
        assertThat(toRecruiter.body()).contains("Kavya Menon sent their verdict").contains("Verdict: Strong hire")
                .contains("/candidates/" + id).doesNotContain("Calm under the price push-back.");

        String page = http.getForObject("/candidates/" + id, String.class);
        assertThat(page).contains("data-testid=\"interviewer-verdict\"").contains("Strong hire")
                .contains("data-testid=\"round-summary\"").contains("Calm under the price push-back.")
                .contains("data-status=\"FEEDBACK_IN\"").contains("data-testid=\"interviewer-link\"");
        assertThat(http.getForObject("/interviewer/" + token + "?c=" + id, String.class)).contains("data-testid=\"feedback-sent\"");

        // A recruiter note added afterwards does not hide the interviewer's verdict; the History names who sent what.
        saveFeedback.save(id, Stage.ROUND_2, "Spoke to Kavya, see her notes.");
        String after = http.getForObject("/candidates/" + id, String.class);
        assertThat(after).contains("data-testid=\"interviewer-verdict\"").contains("data-testid=\"round-summary\"")
                .contains("Spoke to Kavya, see her notes.")
                .contains("(Kavya Menon), sent from their page: Strong hire. Calm under the price push-back. (with a transcript)")
                .doesNotContain("entered by the recruiter: null");

        // No transcript: no summary, and the feedback stands on the verdict alone.
        RoundFeedback verdictOnly = send.send(token, id, Stage.ROUND_2, HireVerdict.WEAK_HIRE, null, "  ");
        assertThat(verdictOnly.summaryStatus()).isNull();
        assertThat(verdictOnly.feedback()).isNull();
        assertThat(feedback.findByCandidate(id).getFirst().verdict()).isEqualTo(HireVerdict.WEAK_HIRE);
    }

    @Test
    void theRecruiterSeesTheSuggestedInterviewerWithItsReasonAndEachOnesWeek() {
        long id = inRoundOne("iv.suggest@example.com");
        String page = http.getForObject("/candidates/" + id, String.class);
        // The fake plan's round 2 is run by a sales manager: a sales manager is suggested, with why and their week.
        assertThat(page).contains("data-testid=\"interviewer-suggestion\"").contains("Sales manager, matches the round")
                .contains("in the next 7 days").contains(" this week<");
    }

    private long inRoundTwo(String email, String interviewerName) {
        long id = inRoundOne(email);
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, interviewer(interviewerName).id());
        return id;
    }

    /** In round 1 with a scored AI interview that says advance: the next move is into round 2. */
    private long inRoundOne(String email) {
        long goal = createGoal.create("Hire 5 SDRs, interviewer test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(goal).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(goal, "Alex Recruiter");
        long id = candidates.create(goal, "Interviewer Page Candidate", email, "f",
                "Sold software to clinics for three years.").id();
        events.record(StageEvent.entry(id, Actor.RECRUITER, "Resume uploaded"));
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        jdbc.sql("""
                UPDATE interview SET status = 'COMPLETED', scoring_status = 'DONE', decision = 'ADVANCE'
                WHERE candidate_id = :id
                """).param("id", id).update();
        return id;
    }

    private Interviewer interviewer(String name) {
        return interviewers.findActive().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    private EmailMessage email(long candidateId, EmailKind kind) {
        List<EmailMessage> all = outbox.findByCandidate(candidateId);
        return all.stream().filter(e -> e.kind() == kind).findFirst().orElseThrow();
    }
}
