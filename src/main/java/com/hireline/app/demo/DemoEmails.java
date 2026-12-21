package com.hireline.app.demo;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.hireline.app.email.QueueEmail;
import com.hireline.app.email.RecruiterAlerts;
import com.hireline.app.scheduling.BookingLinks;
import com.hireline.app.scheduling.SchedulingSettings;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.Stage;
import com.hireline.core.email.EmailKind;
import com.hireline.core.interview.Decision;
import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.DemoDatabase;
import com.hireline.core.profile.Round;
import com.hireline.core.scheduling.Booking;

/**
 * The emails each seeded step would have sent (21 Dec, from the user: more scenarios in the demo, emails included):
 * made from our templates through {@link QueueEmail} and {@link RecruiterAlerts}, with the values the app's own
 * senders use, then marked sent at the step's time, in the seed's transaction. None is ever handed to the sender,
 * so nothing reaches Mailpit or anyone. Left out: booking confirmations and reminders, and next-round emails for
 * people who already left the round (the seed keeps no booking link for them).
 */
@Component
@Profile("demo")
class DemoEmails {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy");

    private final QueueEmail queueEmail;
    private final RecruiterAlerts alerts;
    private final DemoDatabase db;
    private final BookingLinks bookingLinks;
    private final SchedulingSettings scheduling;
    private final String publicBaseUrl;

    DemoEmails(QueueEmail queueEmail, RecruiterAlerts alerts, DemoDatabase db, BookingLinks bookingLinks,
               SchedulingSettings scheduling, @Value("${hireline.public-base-url}") String publicBaseUrl) {
        this.queueEmail = queueEmail;
        this.alerts = alerts;
        this.db = db;
        this.bookingLinks = bookingLinks;
        this.scheduling = scheduling;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    void thankYou(Candidate candidate, String role, Duration ago) {
        send(candidate, EmailKind.THANK_YOU, null, Map.of("name", candidate.name(), "role", role), ago);
    }

    void invite(Candidate candidate, String role, String interviewToken, Instant expires, Duration ago) {
        send(candidate, EmailKind.INTERVIEW_INVITE, Stage.ROUND_1, Map.of(
                "name", candidate.name(),
                "role", role,
                "expires", DAY.format(expires.atZone(ZoneId.systemDefault())),
                "interviewLink", publicBaseUrl + "/interview/" + interviewToken), ago);
    }

    void nextRound(Candidate candidate, String role, Stage to, Round round, Interviewer interviewer, Booking link,
                   Duration ago) {
        send(candidate, EmailKind.NEXT_ROUND, to, Map.of(
                "name", candidate.name(),
                "role", role,
                "roundNumber", String.valueOf(to.roundNumber()),
                "roundName", round.name(),
                "interviewerName", interviewer.name(),
                "interviewerRole", interviewer.role(),
                "checks", round.checks(),
                "bookingLink", bookingLinks.link(link),
                "bookingExpires", DAY.format(link.expiresAt().atZone(scheduling.zone()))), ago);
    }

    void offer(Candidate candidate, String role, Duration ago) {
        send(candidate, EmailKind.OFFER, Stage.OFFER, Map.of("name", candidate.name(), "role", role), ago);
    }

    void rejection(Candidate candidate, String role, Duration ago) {
        send(candidate, EmailKind.REJECTION, Stage.REJECTED, Map.of("name", candidate.name(), "role", role,
                "feedback", ""), ago);
    }

    void interviewScored(Candidate candidate, Decision decision, boolean flagged, Duration ago) {
        alerts.interviewScored(candidate.id(), decision, flagged);
        db.markEmailsSent(candidate.id(), ago);
    }

    void verdictIn(Candidate candidate, Stage round, Interviewer interviewer, HireVerdict verdict, Duration ago) {
        alerts.verdictIn(candidate, round, interviewer, verdict);
        db.markEmailsSent(candidate.id(), ago);
    }

    private void send(Candidate candidate, EmailKind kind, Stage forStage, Map<String, String> values, Duration ago) {
        Map<String, String> all = new java.util.HashMap<>(values);
        all.put("deleteLink", publicBaseUrl + "/privacy/" + candidate.accessToken());
        queueEmail.queue(candidate.id(), candidate.email(), kind, forStage, all, Duration.ZERO);
        db.markEmailsSent(candidate.id(), ago);
    }
}
