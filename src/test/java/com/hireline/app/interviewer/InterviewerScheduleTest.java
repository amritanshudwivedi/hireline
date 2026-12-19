package com.hireline.app.interviewer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.app.scheduling.BookInterview;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.StageEventRepository;

/**
 * An interviewer's schedule: Upcoming (earliest booked first, then not booked yet) and Completed (newest first,
 * including candidates who have left the round). The recruiter sees any interviewer's, read-only.
 */
@HireLineIntegrationTest
class InterviewerScheduleTest {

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
    @Autowired InterviewerRounds rounds;
    @Autowired SendRoundFeedback sendFeedback;
    @Autowired com.hireline.app.candidate.SaveRoundFeedback saveFeedback;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;

    @Test
    void upcomingIsEarliestFirstAndCompletedKeepsWhoHasMovedOn() {
        Interviewer kavya = interviewer("Kavya Menon");
        long later = inRoundTwo("sched.later@example.com", kavya);
        long sooner = inRoundTwo("sched.sooner@example.com", kavya);
        long unbooked = inRoundTwo("sched.unbooked@example.com", kavya);
        long held = inRoundTwo("sched.held@example.com", kavya);
        long left = inRoundTwo("sched.left@example.com", kavya);
        book(later, true);
        book(sooner, false);
        bookInPast(held, 26);
        bookInPast(left, 50);
        moveStage.move(left, Stage.ROUND_2, Stage.REJECTED, "Not a fit for the team.", null);
        List<Long> mine = List.of(later, sooner, unbooked, held, left);

        var page = rounds.forToken(kavya.accessToken()).orElseThrow();
        assertThat(ids(page.upcoming(), mine)).containsExactly(sooner, later, unbooked);
        assertThat(ids(page.completed(), mine)).containsExactly(held, left); // newest first
        assertThat(page.completed()).filteredOn(i -> i.candidate().id() == left).singleElement()
                .satisfies(i -> assertThat(i.inRound()).isFalse());
        assertThat(page.tabOf(held)).isEqualTo(InterviewerRounds.Page.Tab.COMPLETED);
        assertThat(page.tabOf(sooner)).isEqualTo(InterviewerRounds.Page.Tab.UPCOMING);

        // Their page: a list, Upcoming by default, Completed on its tab; a click (?c=) opens one's details, the first
        // by default. A verdict only while the candidate is in the round.
        String path = "/interviewer/" + kavya.accessToken();
        String upcoming = list(http.getForObject(path, String.class));
        assertThat(upcoming).contains(row(sooner)).doesNotContain(row(held));
        assertThat(upcoming.indexOf(row(sooner))).isLessThan(upcoming.indexOf(row(later)));
        String completed = list(http.getForObject(path + "?tab=completed", String.class));
        assertThat(completed).contains(row(held)).contains(row(left)).doesNotContain(row(sooner));
        String leftDetails = section(http.getForObject(path + "?tab=completed&c=" + left, String.class), left);
        assertThat(leftDetails).contains("data-testid=\"moved-on\"").doesNotContain("send-verdict")
                .doesNotContain("interviewer-resume");
        assertThat(section(http.getForObject(path + "?tab=completed&c=" + held, String.class), held)).contains("send-verdict");
        // One candidate's details at a time.
        assertThat(http.getForObject(path + "?tab=completed&c=" + held, String.class))
                .doesNotContain("id=\"c" + left + "\"");

        // Rohan's page shows none of them.
        assertThat(ids(rounds.forToken(interviewer("Rohan Kapoor").accessToken()).orElseThrow().upcoming(), mine)).isEmpty();
    }

    /** Found on the demo app: a verdict sent before the booked hour left the interview under Upcoming. */
    @Test
    void anInterviewIsCompletedOnceTheVerdictIsInEvenBeforeItsBookedHour() {
        Interviewer kavya = interviewer("Kavya Menon");
        long early = inRoundTwo("sched.early@example.com", kavya);
        book(early, false); // ahead
        assertThat(rounds.forToken(kavya.accessToken()).orElseThrow().tabOf(early)).isEqualTo(InterviewerRounds.Page.Tab.UPCOMING);

        sendFeedback.send(kavya.accessToken(), early, Stage.ROUND_2, com.hireline.core.candidate.HireVerdict.STRONG_HIRE, null, null);
        var page = rounds.forToken(kavya.accessToken()).orElseThrow();
        assertThat(page.tabOf(early)).isEqualTo(InterviewerRounds.Page.Tab.COMPLETED);
        assertThat(page.upcoming()).noneMatch(i -> i.candidate().id() == early);
        String details = section(http.getForObject("/interviewer/" + kavya.accessToken() + "?c=" + early, String.class), early);
        assertThat(details).contains("Booked: ").doesNotContain("Held: ") // its hour is still ahead
                .contains("data-testid=\"feedback-sent\"").contains("send-verdict"); // a newer verdict can still be sent
        // The recruiter's view splits the same way.
        assertThat(http.getForObject("/interviewers?interviewer=" + kavya.id() + "&tab=completed", String.class))
                .contains("data-candidate=\"" + early + "\"");
    }

    /** Found in review: a note the recruiter types must not take an interview still ahead off the interviewer's list. */
    @Test
    void aRecruiterNoteDoesNotMoveAnInterviewStillAheadToCompleted() {
        Interviewer kavya = interviewer("Kavya Menon");
        long ahead = inRoundTwo("sched.note@example.com", kavya);
        book(ahead, false);
        saveFeedback.save(ahead, Stage.ROUND_2, "Spoke to the candidate about timing.");
        assertThat(rounds.forToken(kavya.accessToken()).orElseThrow().tabOf(ahead)).isEqualTo(InterviewerRounds.Page.Tab.UPCOMING);
    }

    @Test
    void afterARejectAndUndoTheOldInterviewIsAPastOneAndTheNewVisitIsUpcoming() {
        Interviewer kavya = interviewer("Kavya Menon");
        long back = inRoundTwo("sched.back@example.com", kavya);
        bookInPast(back, 40);
        moveStage.move(back, Stage.ROUND_2, Stage.REJECTED, "Rejected by mistake.", null);
        moveStage.move(back, Stage.REJECTED, Stage.ROUND_2, "Undo: wrong candidate.", kavya.id());

        var page = rounds.forToken(kavya.accessToken()).orElseThrow();
        assertThat(page.upcoming()).filteredOn(i -> i.candidate().id() == back).singleElement()
                .satisfies(i -> assertThat(i.start()).isNull()); // the new link is not booked yet
        assertThat(page.completed()).filteredOn(i -> i.candidate().id() == back).singleElement()
                .satisfies(i -> assertThat(i.inRound()).isFalse()); // the earlier visit's interview, closed

        // The new visit is booked and held too: Completed has both, and each row opens its own interview.
        book(back, false);
        jdbc.sql("UPDATE interview_booking SET slot_start = slot_start - interval '30 days', slot_end = slot_end - interval '30 days'"
                + " WHERE candidate_id = :id AND status = 'BOOKED' AND slot_start > now()").param("id", back).update();
        var both = rounds.forToken(kavya.accessToken()).orElseThrow().completed().stream()
                .filter(i -> i.candidate().id() == back).toList();
        assertThat(both).extracting(InterviewerRounds.Item::inRound).containsExactlyInAnyOrder(true, false);
        long older = both.stream().filter(i -> !i.inRound()).findFirst().orElseThrow().bookingId();
        String path = "/interviewer/" + kavya.accessToken() + "?tab=completed&c=" + back;
        assertThat(section(http.getForObject(path, String.class), back)).contains("send-verdict"); // the current one
        assertThat(section(http.getForObject(path + "&b=" + older, String.class), back))
                .contains("data-testid=\"moved-on\"").doesNotContain("send-verdict");
        assertThat(http.getForObject(path, String.class).split("class=\"selected\"", -1)).hasSize(2); // one row picked
    }

    /**
     * Found on the demo app: candidates moved into round 2 before booking links existed (step 8) have none, and the
     * page told the interviewer they "pick a time from their link". Each case now says what is true; a booked time
     * reads "… IST" once.
     */
    @Test
    void theInterviewerIsToldWhyThereIsNoTimeYet() {
        Interviewer kavya = interviewer("Kavya Menon");
        long noLink = inRoundTwo("sched.nolink@example.com", kavya);
        jdbc.sql("DELETE FROM interview_booking WHERE candidate_id = :id").param("id", noLink).update(); // as before step 8
        long open = inRoundTwo("sched.open@example.com", kavya);
        long expired = inRoundTwo("sched.expired@example.com", kavya);
        jdbc.sql("UPDATE interview_booking SET expires_at = now() - interval '1 hour' WHERE candidate_id = :id")
                .param("id", expired).update();
        long booked = inRoundTwo("sched.booked@example.com", kavya);
        book(booked, false);

        var upcoming = rounds.forToken(kavya.accessToken()).orElseThrow().upcoming();
        assertThat(notBooked(upcoming, noLink)).startsWith("No booking link");
        assertThat(notBooked(upcoming, open)).startsWith("Not booked yet: the candidate picks a time from their link (open until");
        assertThat(notBooked(upcoming, expired)).startsWith("Their booking link expired unused");
        assertThat(notBooked(upcoming, booked)).isNull();
        String path = "/interviewer/" + kavya.accessToken();
        assertThat(section(http.getForObject(path + "?c=" + booked, String.class), booked))
                .contains("Booked: ").contains(" IST").doesNotContain("IST IST");
        assertThat(section(http.getForObject(path + "?c=" + noLink, String.class), noLink))
                .contains("No booking link").doesNotContain("from their link");
        // In the list: booked ones first, then those without a time, each saying why in a few words.
        String list = list(http.getForObject(path, String.class));
        assertThat(list.indexOf(row(booked))).isLessThan(list.indexOf(row(noLink)));
        assertThat(list).contains("No booking link").contains("Link expired");
    }

    private static String notBooked(List<InterviewerRounds.Item> items, long candidateId) {
        var notBooked = items.stream().filter(i -> i.candidate().id() == candidateId).findFirst().orElseThrow().notBooked();
        return notBooked == null ? null : notBooked.detail();
    }

    @Test
    void theRecruiterPicksAnInterviewerAndSeesTheirScheduleReadOnly() {
        Interviewer kavya = interviewer("Kavya Menon");
        long held = inRoundTwo("sched.recruiter@example.com", kavya);
        bookInPast(held, 30);
        String list = http.getForObject("/interviewers?interviewer=" + kavya.id() + "&tab=completed", String.class);
        assertThat(list).contains("data-testid=\"interviewer-select\"").contains("data-testid=\"schedule-row\" data-candidate=\"" + held + "\"")
                .contains("Waiting for feedback").doesNotContain("send-verdict").doesNotContain("name=\"verdict\"");
        assertThat(http.getForObject("/interviewers", String.class)).doesNotContain("data-testid=\"schedule-row\"");
        // Feedback the recruiter typed in counts as in.
        saveFeedback.save(held, Stage.ROUND_2, "Kavya said: strong discovery questions.");
        assertThat(http.getForObject("/interviewers?interviewer=" + kavya.id() + "&tab=completed", String.class))
                .contains("Feedback in (entered by the recruiter)");
        assertThat(http.getForEntity("/interviewers?interviewer=999999", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    private static List<Long> ids(List<InterviewerRounds.Item> items, List<Long> mine) {
        return items.stream().map(i -> i.candidate().id()).filter(mine::contains).toList();
    }

    /** The list part of the interviewer's page (before the details). */
    private static String list(String page) {
        return page.substring(page.indexOf("data-testid=\"schedule-list\""), page.indexOf("id=\"detail\""));
    }

    private static String row(long candidateId) {
        return "data-candidate=\"" + candidateId + "\""; // inside the list part, only rows carry it
    }

    private static String section(String page, long candidateId) {
        int from = page.indexOf("id=\"c" + candidateId + "\"");
        int to = page.indexOf("</section>", from);
        return page.substring(from, to);
    }

    /** Books the earliest or the latest free time on the candidate's link. */
    private void book(long candidateId, boolean latest) {
        var link = bookings.findByCandidate(candidateId).getFirst();
        var free = bookInterview.open(link.token()).orElseThrow().free();
        bookInterview.book(link.token(), latest ? free.getLast().start() : free.getFirst().start());
    }

    /** A booked interview that has already happened (hours ago; a few seconds apart so times stay unique). */
    private void bookInPast(long candidateId, int hoursAgo) {
        book(candidateId, false);
        jdbc.sql("""
                UPDATE interview_booking
                SET slot_start = now() - make_interval(hours => :h, secs => :s),
                    slot_end = now() - make_interval(hours => :h - 1, secs => :s)
                WHERE candidate_id = :id AND status = 'BOOKED'
                """).param("h", hoursAgo).param("s", (int) (System.nanoTime() % 3000)).param("id", candidateId).update();
    }

    private long inRoundTwo(String email, Interviewer interviewer) {
        long goal = createGoal.create("Hire 5 SDRs, schedule test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(goal).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(goal, "Alex Recruiter");
        long id = candidates.create(goal, "Schedule " + email.substring(0, email.indexOf('@')), email, "f",
                "Sold software to clinics.").id();
        events.record(StageEvent.entry(id, Actor.RECRUITER, "Resume uploaded"));
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        jdbc.sql("UPDATE interview SET status = 'COMPLETED', scoring_status = 'DONE', decision = 'ADVANCE' WHERE candidate_id = :id")
                .param("id", id).update();
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, interviewer.id());
        return id;
    }

    private Interviewer interviewer(String name) {
        return interviewers.findActive().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }
}
