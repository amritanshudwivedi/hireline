package com.hireline.app.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.InvalidInputException;
import com.hireline.app.candidate.MoveStage;
import com.hireline.app.candidate.SaveRoundFeedback;
import com.hireline.app.email.RetryEmail;
import com.hireline.app.goal.CreateGoal;
import com.hireline.app.goal.ReviewRoleProfile;
import com.hireline.app.interview.InviteToInterview;
import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailStatus;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.BookingRepository;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.port.InterviewerRepository;
import com.hireline.core.port.RoundFeedbackRepository;
import com.hireline.core.port.StageEventRepository;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.Slot;
import com.hireline.core.scheduling.SlotTakenException;

/**
 * Step 8 on a real Postgres: the link in the next-round email, booking a slot, the confirmation email, double
 * booking, expiry, and what a later move does. Every test uses its own goal; interviewers' slots are shared,
 * so each test books from the times still free.
 */
@HireLineIntegrationTest
class BookingFlowTest {

    private static final java.time.ZoneId IST = java.time.ZoneId.of("Asia/Kolkata");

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
    @Autowired RetryEmail retryEmail;
    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;
    @Autowired SaveRoundFeedback saveFeedback;
    @Autowired RoundFeedbackRepository roundFeedback;

    @Test
    void theNextRoundEmailHasTheBookingLinkAndBookingSendsAConfirmation() {
        long id = inRoundTwo("book.happy@example.com", "Rohan Kapoor");
        Booking link = latest(id);
        assertThat(link.state(Instant.now())).isEqualTo(Booking.State.OPEN);
        assertThat(link.expiresAt()).isAfter(Instant.now().plus(Duration.ofDays(6)));
        assertThat(email(id, EmailKind.NEXT_ROUND).body()).contains("/book/" + link.token())
                .contains("Indian Standard Time");

        BookInterview.View view = bookInterview.open(link.token()).orElseThrow();
        assertThat(view.bookable()).isTrue();
        assertThat(view.interviewer().name()).isEqualTo("Rohan Kapoor");
        assertThat(view.round().name()).isEqualTo("Deal review");
        assertThat(http.getForObject("/book/" + link.token(), String.class)).contains("data-testid=\"slot\"");

        Slot slot = view.free().getFirst();
        Booking booked = bookInterview.book(link.token(), slot.start());
        assertThat(booked.status()).isEqualTo(Booking.Status.BOOKED);
        assertThat(booked.slot()).isEqualTo(slot);

        EmailMessage confirmation = email(id, EmailKind.BOOKING_CONFIRMED);
        assertThat(confirmation.forStage()).isEqualTo(Stage.ROUND_2);
        assertThat(confirmation.body()).contains("Rohan Kapoor").contains(" IST");
        assertThat(http.getForObject("/book/" + link.token(), String.class)).contains("data-testid=\"booked\"");
        assertThatThrownBy(() -> bookInterview.book(link.token(), view.free().get(1).start()))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("already booked");

        String page = http.getForObject("/candidates/" + id, String.class);
        assertThat(page).contains("data-state=\"BOOKED\"").contains("data-testid=\"history-booking\"")
                .contains("Candidate booked Round 2 with Rohan Kapoor");
    }

    @Test
    void someoneElseTookTheTimeFirst() {
        long first = inRoundTwo("book.first@example.com", "Leela Iyer");
        long second = inRoundTwo("book.second@example.com", "Leela Iyer");
        Slot slot = bookInterview.open(latest(first).token()).orElseThrow().free().getFirst();
        bookInterview.book(latest(first).token(), slot.start());

        // The page stops offering it, and a stale page that still sends it gets a friendly message.
        assertThat(bookInterview.open(latest(second).token()).orElseThrow().free()).doesNotContain(slot);
        assertThatThrownBy(() -> bookInterview.book(latest(second).token(), slot.start()))
                .isInstanceOf(SlotTakenException.class);
        var form = new LinkedMultiValueMap<String, String>();
        form.add("slot", slot.start().toString());
        assertThat(http.postForObject("/book/" + latest(second).token(), form, String.class))
                .contains("data-testid=\"slot-taken\"").contains("Just booked by someone else. Pick another time.");
        assertThat(latest(second).status()).isEqualTo(Booking.Status.OPEN);
    }

    /** The unique index decides, not the free-slot check: two links writing the same time, one wins. */
    @Test
    void theDatabaseStopsADoubleBooking() throws Exception {
        long a = inRoundTwo("book.race.a@example.com", "Sana Qureshi");
        long b = inRoundTwo("book.race.b@example.com", "Sana Qureshi");
        Slot slot = bookInterview.open(latest(a).token()).orElseThrow().free().getFirst();

        List<Callable<Boolean>> both = List.of(() -> tryBook(latest(a).token(), slot), () -> tryBook(latest(b).token(), slot));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Boolean> results = new ArrayList<>();
        for (Future<Boolean> f : pool.invokeAll(both)) {
            results.add(f.get());
        }
        pool.shutdown();
        assertThat(results).containsExactlyInAnyOrder(true, false);

        // Straight at the repository too, past the use case's own check.
        long c = inRoundTwo("book.race.c@example.com", "Sana Qureshi");
        assertThatThrownBy(() -> bookings.book(latest(c).id(), slot)).isInstanceOf(SlotTakenException.class);
    }

    @Test
    void anExpiredLinkCannotBook() {
        long id = inRoundTwo("book.expired@example.com", "Arjun Bhatia");
        Booking link = latest(id);
        Slot slot = bookInterview.open(link.token()).orElseThrow().free().getFirst();
        jdbc.sql("UPDATE interview_booking SET expires_at = now() - interval '1 minute' WHERE id = :id")
                .param("id", link.id()).update();

        assertThat(bookInterview.open(link.token()).orElseThrow().why()).contains("expired");
        assertThatThrownBy(() -> bookInterview.book(link.token(), slot.start()))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("expired");
        assertThat(http.getForObject("/book/no-such-link", String.class)).contains("This link is not valid.");
    }

    @Test
    void aRejectClosesTheLinkFreesAFutureSlotAndCancelsTheUnsentConfirmation() {
        long id = inRoundTwo("book.reject@example.com", "Kavya Menon");
        Booking link = latest(id);
        Slot slot = bookInterview.open(link.token()).orElseThrow().free().getFirst();
        bookInterview.book(link.token(), slot.start());

        moveStage.move(id, Stage.ROUND_2, Stage.REJECTED, "Withdrew", null);

        Booking released = latest(id);
        assertThat(released.state(Instant.now())).isEqualTo(Booking.State.RELEASED);
        assertThat(email(id, EmailKind.BOOKING_CONFIRMED).status()).isEqualTo(EmailStatus.CANCELLED);
        long other = inRoundTwo("book.after.reject@example.com", "Kavya Menon");
        assertThat(bookInterview.open(latest(other).token()).orElseThrow().free()).contains(slot);
        assertThat(http.getForObject("/candidates/" + id, String.class)).contains("Booking released");

        // Undo the reject (a human round takes an interviewer): the old link stays closed, and a new one is open
        // for the recruiter to share; an undo sends no email, so no new "next round" email.
        long nextRoundEmails = outbox.findByCandidate(id).stream().filter(e -> e.kind() == EmailKind.NEXT_ROUND).count();
        moveStage.move(id, Stage.REJECTED, Stage.ROUND_2, "Withdrew by mistake", interviewer("Kavya Menon"));
        assertThatThrownBy(() -> bookInterview.book(link.token(), slot.start())).isInstanceOf(InvalidInputException.class);
        assertThat(latest(id).state(Instant.now())).isEqualTo(Booking.State.OPEN);
        assertThat(outbox.findByCandidate(id).stream().filter(e -> e.kind() == EmailKind.NEXT_ROUND).count())
                .isEqualTo(nextRoundEmails);
    }

    @Test
    void aMoveAfterTheInterviewKeepsThePastBookingAndOpensTheNextRoundsLink() {
        long id = inRoundTwo("book.forward@example.com", "Kavya Menon");
        Booking link = latest(id);
        bookInterview.book(link.token(), bookInterview.open(link.token()).orElseThrow().free().getFirst().start());
        jdbc.sql("""
                UPDATE interview_booking SET slot_start = now() - interval '1 day',
                                             slot_end = now() - interval '23 hours' WHERE id = :id
                """).param("id", link.id()).update();

        moveStage.move(id, Stage.ROUND_2, Stage.ROUND_3, "Good deal review", interviewer("Rohan Kapoor"));

        assertThat(bookings.findByToken(link.token()).orElseThrow().status()).isEqualTo(Booking.Status.BOOKED);
        assertThat(latest(id).forStage()).isEqualTo(Stage.ROUND_3);
        assertThat(latest(id).state(Instant.now())).isEqualTo(Booking.State.OPEN);
    }

    @Test
    void aFailedNextRoundEmailIsNotSentAgainWithADeadLink() {
        long id = inRoundTwo("book.retry@example.com", "Arjun Bhatia");
        EmailMessage nextRound = email(id, EmailKind.NEXT_ROUND);
        jdbc.sql("UPDATE email_message SET status = 'FAILED' WHERE id = :id").param("id", nextRound.id()).update();
        jdbc.sql("UPDATE interview_booking SET expires_at = now() - interval '1 minute' WHERE id = :id")
                .param("id", latest(id).id()).update();

        assertThatThrownBy(() -> retryEmail.retry(id, nextRound.id()))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("booking link is no longer open");
    }

    /** Code review: after a reject and undo, the newest link is open, but the one in the failed email is closed. */
    @Test
    void aFailedNextRoundEmailIsCheckedForItsOwnLinkNotTheNewestOne() {
        long id = inRoundTwo("book.retry.undo@example.com", "Arjun Bhatia");
        EmailMessage nextRound = email(id, EmailKind.NEXT_ROUND);
        jdbc.sql("UPDATE email_message SET status = 'FAILED' WHERE id = :id").param("id", nextRound.id()).update();
        moveStage.move(id, Stage.ROUND_2, Stage.REJECTED, "Wrong candidate", null);
        moveStage.move(id, Stage.REJECTED, Stage.ROUND_2, "Right candidate after all", interviewer("Arjun Bhatia"));
        assertThat(latest(id).state(Instant.now())).isEqualTo(Booking.State.OPEN);

        assertThatThrownBy(() -> retryEmail.retry(id, nextRound.id()))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("booking link is no longer open");
    }

    /** Sending a time again on a booked link (back button, double click) shows the booking, not an error. */
    @Test
    void submittingATimeAgainShowsTheBooking() {
        long id = inRoundTwo("book.twice@example.com", "Arjun Bhatia");
        Booking link = latest(id);
        List<Slot> free = bookInterview.open(link.token()).orElseThrow().free();
        bookInterview.book(link.token(), free.getFirst().start());

        var form = new LinkedMultiValueMap<String, String>();
        form.add("slot", free.get(1).start().toString());
        // The client follows the redirect back to the booking page.
        assertThat(http.postForObject("/book/" + link.token(), form, String.class))
                .contains("data-testid=\"booked\"").contains("You're booked").contains("with\n        <span>Arjun Bhatia</span>")
                .doesNotContain("already booked");
        assertThat(latest(id).slot()).isEqualTo(free.getFirst());
    }

    /** Feedback is saved without a move; the status follows it, and a move needs no feedback text. */
    @Test
    void feedbackIsSavedOnItsOwnAndTheRoundStatusFollowsIt() {
        long id = inRoundTwo("feedback.flow@example.com", "Kavya Menon");
        jdbc.sql("UPDATE candidate SET ai_facts_status = 'DONE' WHERE id = :id").param("id", id).update();
        assertThat(http.getForObject("/candidates/" + id, String.class))
                .contains("data-status=\"WAITING_TO_BOOK\"")
                .contains(">waiting for the candidate to book a time with Kavya Menon<")
                .contains("Add a note on this decision (optional, internal)").doesNotContain("Round notes");

        // The booked hour has passed: waiting for feedback.
        Slot slot = bookInterview.open(latest(id).token()).orElseThrow().free().getFirst();
        bookInterview.book(latest(id).token(), slot.start());
        jdbc.sql("UPDATE interview_booking SET slot_start = now() - interval '3 hours', slot_end = now() - interval '2 hours' WHERE id = :id")
                .param("id", latest(id).id()).update();
        assertThat(http.getForObject("/candidates/" + id, String.class))
                .contains("data-status=\"WAITING_FOR_FEEDBACK\"").contains(">waiting for feedback from Kavya Menon<")
                .contains("Next: save the feedback from Kavya Menon on Round 2, then decide.");

        assertThatThrownBy(() -> saveFeedback.save(id, Stage.ROUND_2, "  "))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Write the interviewer");
        assertThatThrownBy(() -> saveFeedback.save(id, Stage.ROUND_3, "Good"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("has moved");

        var form = new LinkedMultiValueMap<String, String>();
        form.add("round", "ROUND_2");
        form.add("feedback", "Strong discovery, weak on pricing.");
        http.postForEntity("/candidates/" + id + "/feedback", form, String.class);
        RoundFeedback saved = roundFeedback.findByCandidate(id).getFirst();
        assertThat(saved.forStage()).isEqualTo(Stage.ROUND_2);
        assertThat(saved.interviewerId()).isEqualTo(interviewer("Kavya Menon"));
        assertThat(candidates.find(id).orElseThrow().stage()).isEqualTo(Stage.ROUND_2);
        String page = http.getForObject("/candidates/" + id, String.class);
        assertThat(page).contains("data-status=\"FEEDBACK_IN\"").contains(">feedback in, ready to decide<")
                .contains("Strong discovery, weak on pricing.").contains("data-testid=\"history-feedback\"");

        // Feedback is internal: no email carries it.
        assertThat(outbox.findByCandidate(id)).noneMatch(e -> e.body().contains("weak on pricing"));
        assertThat(http.getForObject("/goals/" + candidates.find(id).orElseThrow().goalId(), String.class))
                .contains("data-testid=\"card-round-status\">feedback in<");

        // A reject undone back into the round starts it again: the old visit's feedback does not count.
        moveStage.move(id, Stage.ROUND_2, Stage.REJECTED, "Not a fit", null);
        moveStage.move(id, Stage.REJECTED, Stage.ROUND_2, "Rejected by mistake", interviewer("Arjun Bhatia"));
        assertThat(http.getForObject("/candidates/" + id, String.class))
                .contains("data-status=\"WAITING_TO_BOOK\"").contains("book a time with Arjun Bhatia")
                .doesNotContain("data-testid=\"round-feedback\"");
        assertThat(http.getForObject("/goals/" + candidates.find(id).orElseThrow().goalId(), String.class))
                .contains("data-testid=\"card-round-status\">to book<");

        moveStage.move(id, Stage.ROUND_2, Stage.ROUND_3, null, interviewer("Rohan Kapoor"));
        assertThat(http.getForObject("/candidates/" + id, String.class)).contains("data-status=\"WAITING_TO_BOOK\"");
    }

    /** Two reminders to book go into the outbox with the next-round email; booking cancels them. */
    @Test
    void remindersToBookAreQueuedAndBookingCancelsThem() {
        long id = inRoundTwo("book.remind@example.com", "Leela Iyer");
        Booking link = latest(id);
        List<EmailMessage> reminders = emails(id, EmailKind.BOOKING_REMINDER);
        assertThat(reminders).hasSize(2).allMatch(e -> e.status() == EmailStatus.QUEUED)
                .allMatch(e -> e.forStage() == Stage.ROUND_2).allMatch(e -> e.body().contains("/book/" + link.token()));
        assertThat(reminders).extracting(EmailMessage::sendAfter).anySatisfy(at ->
                assertThat(Duration.between(at, link.expiresAt()).toMinutes()).isBetween(2 * 24 * 60 - 2L, 2 * 24 * 60 + 2L));
        assertThat(reminders).extracting(EmailMessage::sendAfter).anySatisfy(at ->
                assertThat(Duration.between(at, link.expiresAt()).toMinutes()).isBetween(24 * 60 - 2L, 24 * 60 + 2L));
        assertThat(reminders).extracting(EmailMessage::subject)
                .anyMatch(s -> s.startsWith("Reminder: pick a time for round 2"))
                .anyMatch(s -> s.startsWith("Last day to pick a time for round 2"));

        // A reminder that failed is not sent again once the link is booked.
        jdbc.sql("UPDATE email_message SET status = 'FAILED' WHERE id = :id").param("id", reminders.getFirst().id()).update();
        Slot slot = bookInterview.open(link.token()).orElseThrow().free().getFirst();
        bookInterview.book(link.token(), slot.start());
        assertThat(emails(id, EmailKind.BOOKING_REMINDER)).filteredOn(e -> e.status() == EmailStatus.QUEUED).isEmpty();
        assertThatThrownBy(() -> retryEmail.retry(id, reminders.getFirst().id()))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("booked, closed or expired");

        // Cancelling the unsent next-round email on the candidate page cancels its reminders too.
        long cancelled = inRoundTwo("book.remind.cancelled@example.com", "Leela Iyer");
        http.postForEntity("/candidates/" + cancelled + "/emails/" + email(cancelled, EmailKind.NEXT_ROUND).id() + "/cancel",
                null, String.class);
        assertThat(email(cancelled, EmailKind.NEXT_ROUND).status()).isEqualTo(EmailStatus.CANCELLED);
        assertThat(emails(cancelled, EmailKind.BOOKING_REMINDER)).hasSize(2).allMatch(e -> e.status() == EmailStatus.CANCELLED);

        // Any move cancels them too.
        long other = inRoundTwo("book.remind.moved@example.com", "Leela Iyer");
        moveStage.move(other, Stage.ROUND_2, Stage.REJECTED, "Not a fit", null);
        assertThat(emails(other, EmailKind.BOOKING_REMINDER)).allMatch(e -> e.status() == EmailStatus.CANCELLED);
    }

    /** Self-service: the candidate moves their time from the same link, twice at most; the old time is freed. */
    @Test
    void theCandidateChangesTheirTimeFromTheSameLink() {
        long id = inRoundTwo("book.change@example.com", "Kavya Menon");
        jdbc.sql("UPDATE candidate SET ai_facts_status = 'DONE' WHERE id = :id").param("id", id).update();
        String token = latest(id).token();
        List<Slot> free = bookInterview.open(token).orElseThrow().free();
        // Times at least two days out, so the 24-hour rule does not get in the way.
        List<Slot> later = free.stream().filter(s -> s.start().isAfter(Instant.now().plus(Duration.ofDays(2)))).toList();
        Slot first = later.get(0);
        Slot second = later.get(1);
        Slot third = later.get(2);
        bookInterview.book(token, first.start());

        BookInterview.View view = bookInterview.open(token).orElseThrow();
        assertThat(view.changeable()).isTrue();
        assertThat(view.changesLeft()).isEqualTo(2);
        assertThat(view.free()).doesNotContain(first).contains(second);
        assertThat(http.getForObject("/book/" + token, String.class)).contains("data-testid=\"change-time\"")
                .contains("2 changes left");
        assertThat(email(id, EmailKind.BOOKING_CONFIRMED).body()).contains("Your interview is booked.")
                .contains("Need another time? Change it here until 24 hours before the interview (2 changes left)")
                .contains("/book/" + token);

        var form = new LinkedMultiValueMap<String, String>();
        form.add("slot", second.start().toString());
        assertThat(http.postForObject("/book/" + token + "/change", form, String.class)).contains("data-testid=\"booked\"");
        assertThat(latest(id).slot()).isEqualTo(second);
        assertThat(bookings.bookedStarts(interviewer("Kavya Menon"))).doesNotContain(first.start()).contains(second.start());
        // Sending the same new time again (double click) changes nothing.
        bookInterview.reschedule(token, second.start());
        assertThat(bookings.changes(latest(id).id())).hasSize(1);
        EmailMessage moved = emails(id, EmailKind.BOOKING_CONFIRMED).getFirst();
        assertThat(moved.body()).contains("Your interview has moved to a new time (was " + first.label(IST) + ")")
                .contains(second.label(IST)).contains("one more change");

        bookInterview.reschedule(token, third.start());
        assertThat(emails(id, EmailKind.BOOKING_CONFIRMED).getFirst().body()).contains("can no longer be changed online");
        BookInterview.View done = bookInterview.open(token).orElseThrow();
        assertThat(done.changeable()).isFalse();
        assertThat(done.changeWhy()).contains("2 times, the most allowed");
        assertThatThrownBy(() -> bookInterview.reschedule(token, first.start()))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("the most allowed");
        assertThat(http.getForObject("/book/" + token, String.class)).contains("data-testid=\"change-closed\"")
                .doesNotContain("data-testid=\"change-time\"");

        String page = http.getForObject("/candidates/" + id, String.class);
        assertThat(page).contains("Candidate booked Round 2 with Kavya Menon on " + first.label(IST))
                .contains("Candidate moved Round 2 with Kavya Menon from " + first.label(IST) + " to " + second.label(IST))
                .contains("from " + second.label(IST) + " to " + third.label(IST));
    }

    @Test
    void changesCloseADayBeforeAndATakenTimeCannotBeTaken() {
        long id = inRoundTwo("book.change.late@example.com", "Rohan Kapoor");
        String token = latest(id).token();
        List<Slot> free = bookInterview.open(token).orElseThrow().free();
        // The latest free time: the first may be under 24 hours away, where changes have already closed.
        bookInterview.book(token, free.getLast().start());

        // Someone else holds the time this candidate wants: refused, and their own booking stays.
        long other = inRoundTwo("book.change.other@example.com", "Rohan Kapoor");
        Slot wanted = bookInterview.open(token).orElseThrow().free().getFirst();
        bookInterview.book(latest(other).token(), wanted.start());
        assertThatThrownBy(() -> bookInterview.reschedule(token, wanted.start())).isInstanceOf(SlotTakenException.class);
        assertThatThrownBy(() -> bookings.reschedule(latest(id).id(), latest(id).slot(), wanted))
                .isInstanceOf(SlotTakenException.class);
        assertThat(latest(id).slot()).isEqualTo(free.getLast());

        // The interview is 20 hours away: too late to change online.
        jdbc.sql("UPDATE interview_booking SET slot_start = now() + interval '20 hours', slot_end = now() + interval '21 hours' WHERE id = :id")
                .param("id", latest(id).id()).update();
        var form = new LinkedMultiValueMap<String, String>();
        form.add("slot", free.get(3).start().toString());
        assertThat(http.postForObject("/book/" + token + "/change", form, String.class))
                .contains("Changes close 24 hours before the interview");
        assertThat(bookings.changes(latest(id).id())).isEmpty();
    }

    private List<EmailMessage> emails(long candidateId, EmailKind kind) {
        return outbox.findByCandidate(candidateId).stream().filter(e -> e.kind() == kind).toList();
    }

    private boolean tryBook(String token, Slot slot) {
        try {
            bookInterview.book(token, slot.start());
            return true;
        } catch (SlotTakenException e) {
            return false;
        }
    }

    /** A candidate moved into round 2 with this interviewer: the move makes the booking link. */
    private long inRoundTwo(String email, String interviewer) {
        long goal = createGoal.create("Hire 5 SDRs, booking test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(goal).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);
        review.approve(goal, "Alex Recruiter");
        long id = candidates.create(goal, "Booking Candidate", email, "f", "text").id();
        events.record(StageEvent.entry(id, Actor.RECRUITER, "Resume uploaded"));
        moveStage.move(id, Stage.APPLIED, Stage.SCREENED, null, null);
        invite.invite(id);
        jdbc.sql("""
                UPDATE interview SET status = 'COMPLETED', scoring_status = 'DONE', decision = 'ADVANCE'
                WHERE candidate_id = :id
                """).param("id", id).update();
        moveStage.move(id, Stage.ROUND_1, Stage.ROUND_2, null, interviewer(interviewer));
        return id;
    }

    private long interviewer(String name) {
        return interviewers.findActive().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }

    private Booking latest(long candidateId) {
        return bookings.findByCandidate(candidateId).getFirst();
    }

    private EmailMessage email(long candidateId, EmailKind kind) {
        return outbox.findByCandidate(candidateId).stream().filter(e -> e.kind() == kind).findFirst().orElseThrow();
    }
}
