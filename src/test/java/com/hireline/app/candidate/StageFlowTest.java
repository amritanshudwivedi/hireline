package com.hireline.app.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailStatus;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.interview.Decision;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.profile.PlanInUse;

/** Phase 5b: stages follow the candidate's round plan; every move is audited. */
@HireLineIntegrationTest
class StageFlowTest {

    @Autowired CreateGoal createGoal;
    @Autowired ReviewRoleProfile review;
    @Autowired GoalRepository goals;
    @Autowired CandidateRepository candidates;
    @Autowired MoveStage moveStage;
    @Autowired InviteToInterview invite;
    @Autowired StageEventRepository events;
    @Autowired InterviewRepository interviews;
    @Autowired InterviewerRepository interviewers;
    @Autowired JdbcClient jdbc;
    @Autowired com.hireline.core.port.EmailOutbox outbox;
    @Autowired TestRestTemplate http;

    @Test
    void fromAppliedToHiredOnAFourRoundPlan() {
        long id = candidate(goal(4), "full@example.com");
        long kavya = interviewer("Kavya Menon");
        long rohan = interviewer("Rohan Kapoor");

        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id); // SCREENED → ROUND_1, plan pinned
        assertThat(candidates.find(id).orElseThrow().roundPlanSource()).isEqualTo(PlanInUse.Source.PROFILE);
        scoreInterview(id, Decision.ADVANCE);
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, "", kavya);
        moveStage.move(id, Stage.ROUND_2, Stage.ROUND_3, "Strong mock deal; slightly rushed close.", rohan);
        moveStage.move(id, Stage.ROUND_3, Stage.ROUND_4, null, kavya);
        moveStage.move(id, Stage.ROUND_4, Stage.OFFER, "Culture fit: good.", null);
        // The offer email: after the next-round delay, no terms and none of the recruiter's notes.
        var offer = outbox.findByCandidate(id).stream().filter(e -> e.kind() == EmailKind.OFFER).toList();
        assertThat(offer).singleElement().satisfies(e -> {
            assertThat(e.toAddress()).isEqualTo("full@example.com");
            assertThat(e.forStage()).isEqualTo(Stage.OFFER);
            assertThat(e.status()).isEqualTo(EmailStatus.QUEUED);
            assertThat(e.body()).contains("we would like to make you an offer").contains("/privacy/")
                    .doesNotContain("Culture fit");
        });
        moveStage.move(id, Stage.OFFER, Stage.HIRED, "Signed.", null);
        // Hired sends none, and the move cancels the offer email if it had not gone yet.
        assertThat(outbox.findByCandidate(id)).filteredOn(e -> e.kind() == EmailKind.OFFER).singleElement()
                .extracting(EmailMessage::status).isEqualTo(EmailStatus.CANCELLED);

        assertThat(candidates.find(id).orElseThrow().stage()).isEqualTo(Stage.HIRED);
        List<StageEvent.Logged> history = events.findByCandidate(id);
        assertThat(history).extracting(h -> h.event().to()).containsExactly(Stage.APPLIED, Stage.SCREENED, Stage.ROUND_1,
                Stage.ROUND_2, Stage.ROUND_3, Stage.ROUND_4, Stage.OFFER, Stage.HIRED);
        assertThat(history).allMatch(h -> h.event().source() == StageEvent.Source.MANUAL);
        StageEvent intoRound2 = history.get(3).event();
        assertThat(intoRound2.actor()).isEqualTo(Actor.RECRUITER);
        assertThat(intoRound2.recommendation()).isEqualTo(Decision.ADVANCE);
        assertThat(intoRound2.overridesRecommendation()).isFalse();
        assertThat(intoRound2.reason()).isEqualTo("Followed the AI interview's recommendation (ADVANCE).");
        assertThat(intoRound2.interviewerId()).isEqualTo(kavya);
        assertThat(history.get(4).event().reason()).isEqualTo("Strong mock deal; slightly rushed close."); // round notes
        assertThat(history.get(4).interviewerName()).isEqualTo("Rohan Kapoor");

        String page = http.getForObject("/candidates/" + id, String.class);
        assertThat(page).contains("Rohan Kapoor (Regional head of sales)").contains("Strong mock deal")
                .contains("No moves from here.");
    }

    @Test
    void rejectNeedsAReasonAndCanBeUndoneToTheSameStage() {
        long id = candidate(goal(3), "reject@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);

        assertThatThrownBy(() -> moveStage.move(id, Stage.SCREENED, Stage.REJECTED, " ", null))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("reason for the rejection");
        moveStage.move(id, Stage.SCREENED, Stage.REJECTED, "No B2B experience", null);
        assertThatThrownBy(() -> moveStage.move(id, Stage.REJECTED, Stage.APPLIED, "undo", null))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("cannot move to APPLIED");

        moveStage.move(id, Stage.REJECTED, Stage.SCREENED, "Missed the B2B role on page 2", null);
        assertThat(candidates.find(id).orElseThrow().stage()).isEqualTo(Stage.SCREENED);
    }

    @Test
    void advancingAgainstARejectRecommendationIsAnOverrideWithAReason() {
        long id = candidate(goal(3), "override@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        scoreInterview(id, Decision.REJECT);
        long kavya = interviewer("Kavya Menon");

        assertThatThrownBy(() -> moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, "", kavya))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("against the AI interview's recommendation");
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, "Nervous on chat; strong references from last role.", kavya);

        StageEvent event = events.findByCandidate(id).getLast().event();
        assertThat(event.overridesRecommendation()).isTrue();
        assertThat(event.recommendation()).isEqualTo(Decision.REJECT);
        assertThat(http.getForObject("/candidates/" + id, String.class)).contains("override of REJECT");
    }

    @Test
    void humanRoundNeedsAnActiveInterviewer() {
        long id = candidate(goal(3), "panel@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);

        assertThatThrownBy(() -> moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, null))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Choose the interviewer for ROUND_2");
        long inactive = jdbc.sql("SELECT id FROM interviewer WHERE NOT active LIMIT 1").query(Long.class).single();
        assertThatThrownBy(() -> moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, inactive))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("active interviewer");
        assertThat(interviewers.findActive()).extracting(Interviewer::id).doesNotContain(inactive);
    }

    @Test
    void aStaleOrRepeatedMoveMovesNoOne() {
        long id = candidate(goal(3), "stale@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);

        // A second click, or another tab, still showing APPLIED.
        assertThatThrownBy(() -> moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("now in SCREENED");
        assertThat(events.findByCandidate(id)).hasSize(2); // entry + one move
    }

    @Test
    void roundOneIsOnlyEnteredThroughTheInvite() {
        long id = candidate(goal(3), "noinvite@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);

        assertThatThrownBy(() -> moveStage.move(id, Stage.SCREENED, Stage.ROUND_1, null, null))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Invite to AI interview");
        var form = new LinkedMultiValueMap<String, String>();
        form.add("from", "SCREENED");
        form.add("to", "ROUND_1");
        assertThat(http.postForObject("/candidates/" + id + "/stage", form, String.class))
                .contains("to move a screened candidate into round 1");
        assertThat(candidates.find(id).orElseThrow().stage()).isEqualTo(Stage.SCREENED);
        assertThat(interviews.findByCandidate(id)).isEmpty();

        invite.invite(id);
        assertThat(candidates.find(id).orElseThrow().stage()).isEqualTo(Stage.ROUND_1);
        assertThat(interviews.findByCandidate(id)).hasSize(1);
    }

    @Test
    void afterAReInviteOnlyTheNewInterviewsVerdictCounts() {
        long id = candidate(goal(3), "reinvite@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        scoreInterview(id, Decision.REJECT);
        assertThat(moveStage.options(id).recommendation()).isEqualTo(Decision.REJECT);

        invite.invite(id); // the first interview is over: a new link
        assertThat(interviews.findByCandidate(id)).hasSize(2);

        // Not scored yet: no recommendation, so advancing is no override and needs no reason.
        assertThat(moveStage.options(id).recommendation()).isNull();
        assertThat(moveStage.options(id).moves()).filteredOn(m -> m.to() == Stage.ROUND_2)
                .singleElement().satisfies(m -> assertThat(m.override()).isFalse());

        scoreInterview(id, Decision.ADVANCE);
        assertThat(moveStage.options(id).recommendation()).isEqualTo(Decision.ADVANCE);
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, interviewer("Kavya Menon"));
        StageEvent event = events.findByCandidate(id).getLast().event();
        assertThat(event.recommendation()).isEqualTo(Decision.ADVANCE);
        assertThat(event.overridesRecommendation()).isFalse();
    }

    @Test
    void leavingRoundOneClosesTheOpenAiInterview() {
        long goal = goal(3);
        // Rejected before opening the link: the link no longer starts an interview.
        long unused = candidate(goal, "closed-unused@example.com");
        moveStage.move(unused, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(unused);
        String token = interviews.findByCandidate(unused).getFirst().token();
        moveStage.move(unused, Stage.ROUND_1, Stage.REJECTED, "Not a fit after all", null);
        assertThat(interviews.findByCandidate(unused).getFirst().status()).isEqualTo(InterviewStatus.EXPIRED);
        var start = new LinkedMultiValueMap<String, String>();
        start.add("consent", "true");
        assertThat(http.postForObject("/interview/" + token + "/start", start, String.class))
                .contains("This link has already been used or has expired.");
        assertThat(interviews.findByCandidate(unused).getFirst().status()).isEqualTo(InterviewStatus.EXPIRED);
        // Undoing the reject gives the link back (code review).
        moveStage.move(unused, Stage.REJECTED, Stage.ROUND_1, "Rejected by mistake", null);
        assertThat(interviews.findByCandidate(unused).getFirst().status()).isEqualTo(InterviewStatus.PENDING);

        // Moved on in the middle of the interview: it ends unscored and takes no more messages.
        long midway = candidate(goal, "closed-midway@example.com");
        moveStage.move(midway, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(midway);
        String running = interviews.findByCandidate(midway).getFirst().token();
        http.postForObject("/interview/" + running + "/start", start, String.class);
        assertThat(interviews.findByCandidate(midway).getFirst().status()).isEqualTo(InterviewStatus.IN_PROGRESS);
        moveStage.move(midway, Stage.ROUND_1, Stage.ROUND_2, null, interviewer("Kavya Menon"));
        assertThat(interviews.findByCandidate(midway).getFirst().status()).isEqualTo(InterviewStatus.EXPIRED);
        var message = new LinkedMultiValueMap<String, String>();
        message.add("message", "Hello, thanks for your time today.");
        assertThat(http.postForObject("/interview/" + running + "/messages", message, String.class))
                .contains("This interview has ended.");
        assertThat(interviews.findByCandidate(midway).getFirst().candidateTurns()).isZero();
    }

    /** Code review: an undo gives back a started interview even after its invite link's date, and a message the
     *  reject left waiting for the buyer gets its reply. */
    @Test
    void undoingARejectReopensAStartedInterviewAndItsPendingReply() {
        long id = candidate(goal(3), "reopen-started@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        String token = interviews.findByCandidate(id).getFirst().token();
        var start = new LinkedMultiValueMap<String, String>();
        start.add("consent", "true");
        http.postForObject("/interview/" + token + "/start", start, String.class);
        long interview = interviews.findByCandidate(id).getFirst().id();
        // The candidate's message is waiting for the buyer, and the invite link's date has passed since they started.
        jdbc.sql("""
                UPDATE interview SET awaiting_buyer = true, expires_at = now() - interval '1 day',
                    transcript = transcript || jsonb_build_array(jsonb_build_object('speaker', 'CANDIDATE',
                        'text', 'Hi, I would like to understand how you book patients today.', 'at', now()))
                WHERE id = :id
                """).param("id", interview).update();

        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "Clicked the wrong button", null);
        assertThat(interviews.find(interview).orElseThrow().status()).isEqualTo(InterviewStatus.EXPIRED);
        moveStage.move(id, Stage.REJECTED, Stage.ROUND_1, "Rejected by mistake", null);

        assertThat(interviews.find(interview).orElseThrow().status()).isEqualTo(InterviewStatus.IN_PROGRESS);
        await().atMost(Duration.ofSeconds(10)).until(() -> !interviews.find(interview).orElseThrow().awaitingBuyer());
        assertThat(interviews.find(interview).orElseThrow().transcript().getLast().speaker())
                .isEqualTo(com.hireline.core.interview.TranscriptTurn.Speaker.BUYER);
    }

    /** Code review: an interview that ended on its own (time ran out, no answers) stays ended after a reject and undo. */
    @Test
    void anUndoNeverReopensAnInterviewThatEndedOnItsOwn() {
        long id = candidate(goal(3), "ended-own@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        var start = new LinkedMultiValueMap<String, String>();
        start.add("consent", "true");
        http.postForObject("/interview/" + interviews.findByCandidate(id).getFirst().token() + "/start", start, String.class);
        long interview = interviews.findByCandidate(id).getFirst().id();
        interviews.markExpired(interview); // the time limit, with no answers

        moveStage.move(id, Stage.ROUND_1, Stage.REJECTED, "No answers", null);
        moveStage.move(id, Stage.REJECTED, Stage.ROUND_1, "Undo", null);
        assertThat(interviews.find(interview).orElseThrow().status()).isEqualTo(InterviewStatus.EXPIRED);
    }

    @Test
    void anUnknownInterviewLinksChatIsNotFound() {
        assertThat(http.getForEntity("/interview/no-such-token/chat", String.class).getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void illegalMoveFromThePageShowsTheProblemNotAnError() {
        long id = candidate(goal(3), "illegal@example.com");
        var form = new LinkedMultiValueMap<String, String>();
        form.add("from", "APPLIED");
        form.add("to", "OFFER");

        var response = http.postForEntity("/candidates/" + id + "/stage", form, String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("A candidate in APPLIED cannot move to OFFER.");
        assertThat(candidates.find(id).orElseThrow().stage()).isEqualTo(Stage.APPLIED);
    }

    @Test
    void candidateIsPinnedToThePlanTheyEnteredWith() {
        long goalId = goal(3);
        long id = candidate(goalId, "pinned@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);

        // The recruiter approves a 4-round v2 later: this candidate still finishes after round 3.
        review.startNewVersion(goalId);
        jdbc.sql("""
                UPDATE role_profile SET round_plan = round_plan || '[{"name":"Extra","owner":"HUMAN","ownerRole":"CEO","checks":"Vision"}]'
                WHERE goal_id = :goalId AND version = 2
                """).param("goalId", goalId).update();
        review.approve(goalId, "Alex Recruiter");

        assertThat(candidates.find(id).orElseThrow().roundPlanVersion()).isEqualTo(1);
        var options = moveStage.options(id);
        assertThat(options.plan().plan().size()).isEqualTo(3);
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, interviewer("Kavya Menon"));
        moveStage.move(id, Stage.ROUND_2, Stage.ROUND_3, null, interviewer("Kavya Menon"));
        assertThat(moveStage.options(id).moves()).extracting(MoveStage.Option::to).containsExactly(Stage.OFFER, Stage.REJECTED);
    }

    @Test
    void versionWithoutAPlanPinsTheDefaultAndRecordsIt() {
        long goalId = goal(3);
        jdbc.sql("UPDATE role_profile SET round_plan = NULL WHERE goal_id = :goalId").param("goalId", goalId).update();
        long id = candidate(goalId, "legacy@example.com");
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);

        var candidate = candidates.find(id).orElseThrow();
        assertThat(candidate.roundPlanSource()).isEqualTo(PlanInUse.Source.DEFAULT);
        assertThat(candidate.roundPlanVersion()).isEqualTo(1);
        assertThat(moveStage.options(id).plan().plan().size()).isEqualTo(4); // DefaultRoundPlan
        assertThat(http.getForObject("/candidates/" + id, String.class)).contains("the default plan");
    }

    // --- helpers ---

    private long goal(int rounds) {
        long id = createGoal.create("Hire 5 SDRs, stage test " + System.nanoTime(), rounds).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(id).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(id, "Alex Recruiter");
        return id;
    }

    private long candidate(long goalId, String email) {
        long id = candidates.create(goalId, "Stage Candidate", email, "f", "text").id();
        events.record(StageEvent.entry(id, Actor.RECRUITER, "Resume uploaded"));
        return id;
    }

    private long interviewer(String name) {
        return interviewers.findActive().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }

    /** Stands in for finishing and scoring the candidate's latest AI interview: only the rule's decision matters here. */
    private void scoreInterview(long candidateId, Decision decision) {
        jdbc.sql("""
                UPDATE interview SET status = 'COMPLETED', scoring_status = 'DONE', decision = :decision
                WHERE id = (SELECT max(id) FROM interview WHERE candidate_id = :candidateId)
                """).param("decision", decision.name()).param("candidateId", candidateId).update();
    }
}
