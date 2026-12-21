package com.hireline.app.candidate;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.hireline.app.email.QueueEmail;
import com.hireline.app.scheduling.BookingLinks;
import com.hireline.app.scheduling.SchedulingSettings;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.candidate.RejectionFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.EmailOutbox;
import com.hireline.core.port.GoalRepository;
import com.hireline.core.profile.Round;
import com.hireline.core.scheduling.Booking;
import com.hireline.core.scheduling.Slot;

/**
 * Candidate emails on stage moves (design rule 11): template text, through the outbox, after a delay so a
 * wrong move can be caught. Every move first cancels this candidate's stage emails that have not gone yet:
 * a "next round" email never follows a reject, and an undone reject never sends its email.
 * <ul>
 *   <li>Into a human round: "next round", with the round, interviewer, what it covers, and the link to book a
 *       time with that interviewer (step 8).</li>
 *   <li>Into REJECTED: a short, polite email without the recruiter's reason, and only to someone who knows
 *       they are in our process (they applied, or reached round 1). A recruiter-uploaded CV that never heard
 *       from us gets nothing. It carries the recruiter's feedback when they wrote or kept some (the AI drafts it,
 *       DraftRejectionFeedback; the recruiter's reason and notes never go).</li>
 *   <li>Into OFFER: "we would like to make you an offer; the recruiter will contact you", after the next-round delay,
 *       with no terms (salary and dates stay with the recruiter, who calls them). HIRED: none.</li>
 *   <li>Undoing a reject: none. It only cancels the unsent rejection; the candidate already had their
 *       "next round" email. If the rejection went out, the recruiter contacts them personally.</li>
 * </ul>
 */
@Service
public class StageEmails {

    /** Every move cancels these when unsent, the invite included (a re-sent invite must not reach someone rejected). */
    static final List<EmailKind> STAGE_KINDS = List.of(EmailKind.INTERVIEW_INVITE, EmailKind.NEXT_ROUND, EmailKind.REJECTION,
            EmailKind.BOOKING_CONFIRMED, EmailKind.BOOKING_REMINDER, EmailKind.INTERVIEWER_BOOKING, EmailKind.OFFER);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final QueueEmail queueEmail;
    private final EmailOutbox outbox;
    private final GoalRepository goals;
    private final Duration nextRoundDelay;
    private final Duration rejectionDelay;
    private final String publicBaseUrl;
    private final BookingLinks bookingLinks;
    private final SchedulingSettings scheduling;

    public StageEmails(QueueEmail queueEmail, EmailOutbox outbox, GoalRepository goals, BookingLinks bookingLinks,
                       SchedulingSettings scheduling,
                       @Value("${hireline.mail.next-round-delay:15m}") Duration nextRoundDelay,
                       @Value("${hireline.mail.rejection-delay:24h}") Duration rejectionDelay,
                       @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.queueEmail = queueEmail;
        this.bookingLinks = bookingLinks;
        this.scheduling = scheduling;
        this.outbox = outbox;
        this.goals = goals;
        this.nextRoundDelay = nextRoundDelay;
        this.rejectionDelay = rejectionDelay;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    /**
     * @param candidate   as they were before the move
     * @param round       the round they moved into, if any
     * @param interviewer who runs it, for a human round
     * @param bookingLink the link to book that round, made by the same move (with the interviewer)
     * @param feedback    for a reject: the recruiter's feedback for the candidate (their edit of the AI's draft), or blank
     */
    void afterMove(Candidate candidate, Stage to, Round round, Interviewer interviewer, Booking bookingLink,
                   String feedback) {
        outbox.cancelQueued(candidate.id(), STAGE_KINDS);
        if (candidate.stage() == Stage.REJECTED) {
            return; // an undo
        }
        String role = goals.find(candidate.goalId()).map(goal -> goal.role()).orElse("this");
        String deleteLink = publicBaseUrl + "/privacy/" + candidate.accessToken();
        if (interviewer != null && round != null && bookingLink != null) {
            queueEmail.queue(candidate.id(), candidate.email(), EmailKind.NEXT_ROUND, to, Map.of(
                    "name", candidate.name(),
                    "role", role,
                    "roundNumber", String.valueOf(to.roundNumber()),
                    "roundName", round.name(),
                    "interviewerName", interviewer.name(),
                    "interviewerRole", interviewer.role(),
                    "checks", round.checks(),
                    "bookingLink", bookingLinks.link(bookingLink),
                    "bookingExpires", DAY.format(bookingLink.expiresAt().atZone(scheduling.zone())),
                    "deleteLink", deleteLink), nextRoundDelay);
            queueReminders(candidate, to, round, interviewer, bookingLink, role, deleteLink);
        } else if (to == Stage.OFFER) {
            queueEmail.queue(candidate.id(), candidate.email(), EmailKind.OFFER, to, Map.of(
                    "name", candidate.name(),
                    "role", role,
                    "deleteLink", deleteLink), nextRoundDelay);
        } else if (to == Stage.REJECTED && knowsTheyAreInOurProcess(candidate)) {
            queueEmail.queue(candidate.id(), candidate.email(), EmailKind.REJECTION, to, Map.of(
                    "name", candidate.name(),
                    "role", role,
                    "feedback", RejectionFeedback.forEmail(feedback),
                    "deleteLink", deleteLink), rejectionDelay);
        }
    }

    /**
     * Reminders to book (hireline.scheduling.reminders-before-expiry: 2 days before the link expires and on its
     * last day). Queued now with their send time, so they show on the candidate page and can be cancelled;
     * booking or any move cancels them. One that would go before the next-round email is left out.
     */
    private void queueReminders(Candidate candidate, Stage to, Round round, Interviewer interviewer, Booking link,
                                String role, String deleteLink) {
        Instant now = Instant.now();
        for (Duration before : scheduling.remindersBeforeExpiry()) {
            Duration delay = Duration.between(now, link.expiresAt().minus(before));
            if (delay.compareTo(nextRoundDelay) <= 0) {
                continue;
            }
            boolean lastDay = before.compareTo(Duration.ofDays(1)) <= 0;
            queueEmail.queue(candidate.id(), candidate.email(), EmailKind.BOOKING_REMINDER, to, Map.of(
                    "name", candidate.name(),
                    "role", role,
                    "headline", lastDay ? "Last day to pick a time" : "Reminder: pick a time",
                    "roundNumber", String.valueOf(to.roundNumber()),
                    "roundName", round.name(),
                    "interviewerName", interviewer.name(),
                    "bookingLink", bookingLinks.link(link),
                    "bookingExpires", Slot.label(link.expiresAt(), scheduling.zone()),
                    "deleteLink", deleteLink), delay);
        }
    }

    /** They applied themselves, or were invited to round 1 (which pins their round plan). */
    /**
     * Why a reject sends this candidate no email, in words for the recruiter (the Reject form and the Emails record),
     * or empty when it sends one. The same rule as afterMove and QueueEmail; it changes nothing about who gets one.
     */
    public static Optional<String> whyNoRejectionEmail(Candidate candidate) {
        if (!knowsTheyAreInOurProcess(candidate)) {
            return Optional.of("their CV was uploaded by the recruiter and they never heard from us");
        }
        if (candidate.email() == null || candidate.email().isBlank()) {
            return Optional.of("there is no email address on their resume");
        }
        return Optional.empty();
    }

    static boolean knowsTheyAreInOurProcess(Candidate candidate) {
        return candidate.source() == CandidateSource.APPLIED || candidate.roundPlanVersion() != null;
    }
}
