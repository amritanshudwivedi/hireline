package com.hireline.adapter.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.email.EmailKind;
import com.hireline.core.profile.RoundPlan;

/**
 * Plain words for the recruiter pages (docs/ui-declutter-plan.md): "Round 2: Deal review", not ROUND_2;
 * "19 Dec, 12:58" in the company's time zone, not an ISO instant. Templates call it as {@code @labels}.
 */
@Component("labels")
public class Labels {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter TIME_WITH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final ZoneId zone;

    /** @param zone hireline.ui.zone, else the scheduling zone (Asia/Kolkata) */
    public Labels(@Value("${hireline.ui.zone:${hireline.scheduling.zone:Asia/Kolkata}}") String zone) {
        this.zone = ZoneId.of(zone);
    }

    /** "19 Dec, 12:58"; the year is shown only when it is not this year. Empty for null. */
    public String time(Instant at) {
        if (at == null) {
            return "";
        }
        var local = at.atZone(zone);
        return (local.getYear() == Instant.now().atZone(zone).getYear() ? TIME : TIME_WITH_YEAR).format(local);
    }

    /** "31 Mar 2027". Empty for null. */
    public String day(LocalDate date) {
        return date == null ? "" : DAY.format(date);
    }

    /** "Round 2: Deal review" from the plan when there is one, else "Round 2"; "Applied", "Offer", … */
    public String stage(Stage stage, RoundPlan plan) {
        if (stage == null) {
            return "";
        }
        if (plan != null) {
            return plan.label(stage);
        }
        return stage.isRound() ? "Round " + stage.roundNumber() : words(stage);
    }

    /** Who made a move: "Recruiter", "AI", "Candidate", and "(pipeline agent)" for an agent-proposed one. */
    public String actor(StageEvent event) {
        String who = switch (event.actor()) {
            case AI -> "AI";
            case RECRUITER -> "Recruiter";
            case CANDIDATE -> "Candidate";
        };
        return event.source() == StageEvent.Source.AGENT ? who + " (pipeline agent)" : who;
    }

    public String emailKind(EmailKind kind) {
        return switch (kind) {
            case THANK_YOU -> "Thank you";
            case INTERVIEW_INVITE -> "Invite";
            case NEXT_ROUND -> "Next round";
            case REJECTION -> "Rejection";
            case BOOKING_CONFIRMED -> "Booking confirmed";
            case BOOKING_REMINDER -> "Booking reminder";
            case INTERVIEWER_BOOKING -> "To the interviewer: booked";
            case RECRUITER_QUESTION -> "To the recruiter: a question for you";
            case RECRUITER_REPLY -> "Your reply to their question";
            case MANAGER_DECISION -> "To the recruiter: the hiring manager decided";
            case OFFER -> "Offer";
            case INTERVIEWER_VERDICT -> "To the recruiter: the interviewer's verdict";
            case INTERVIEW_SCORED -> "To the recruiter: AI interview scored";
        };
    }

    /** Any enum in plain words: IN_PROGRESS → "In progress". */
    public String words(Enum<?> value) {
        if (value == null) {
            return "";
        }
        String text = value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
