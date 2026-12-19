package com.hireline.adapter.web;

import java.util.ArrayList;
import java.util.List;

import com.hireline.app.candidate.MoveStage;
import com.hireline.app.scheduling.BookingLinks;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.interview.Interview;
import com.hireline.core.profile.RoundPlan;
import com.hireline.core.scoring.ResumeScore;

/**
 * The candidate page's "Next:" line and stage timeline, worked out from data the page already loads
 * (docs/ui-declutter-plan.md). Only words: the moves themselves stay in MoveStage and StageRules.
 */
final class CandidatePage {

    private CandidatePage() {
    }

    /** One step of the timeline. state: done, current, todo, or off (rejected from here). */
    record Step(String label, String state) {
    }

    static String next(Candidate candidate, ResumeScore score, Interview latest, MoveStage.Options stages,
                       BookingLinks.Line booking, RoundPlan plan, Labels labels) {
        switch (candidate.aiFactsStatus()) {
            case EXTRACTING -> {
                return "Next: wait while the AI reads the resume. This page refreshes on its own.";
            }
            case FAILED -> {
                return "Next: the AI could not read the resume. Read it again.";
            }
            default -> {
            }
        }
        Stage stage = candidate.stage();
        String forward = forward(stages, plan, labels);
        return switch (stage) {
            case APPLIED -> score == null ? "Next: review the resume, then screen or reject."
                    : score.mustHavesMet()
                    ? "Next: score " + score.score() + " with all must-haves. Move to Screened, or reject."
                    : "Next: missing must-have (" + String.join(", ", score.missingMustHaves())
                            + "). Screen anyway, or reject with a reason.";
            case SCREENED -> stages.plan() == null ? "Next: approve the role profile to plan the interview rounds."
                    : "Next: invite to the AI interview. It sends a private link by email.";
            case ROUND_1 -> roundOne(latest, stages, forward, labels);
            case OFFER -> "Next: move to Hired once the candidate accepts, or reject.";
            case HIRED -> "Hired. Nothing more to do.";
            case REJECTED -> "Rejected. If that was a mistake, undo the rejection with a reason.";
            default -> humanRound(booking, forward);
        };
    }

    private static String roundOne(Interview latest, MoveStage.Options stages, String forward, Labels labels) {
        if (latest == null) {
            return "Next: invite to the AI interview.";
        }
        return switch (latest.status()) {
            case PENDING -> "Next: wait for the candidate to take the AI interview (link valid until "
                    + labels.time(latest.expiresAt()) + ").";
            case IN_PROGRESS -> "Next: the candidate is in the AI interview right now.";
            case EXPIRED -> "Next: the invite expired unused. Invite again, or reject.";
            case COMPLETED -> {
                if (latest.scoringStatus() != null && latest.scoringStatus().name().equals("FAILED")) {
                    yield "Next: the AI could not score the interview. Try again.";
                }
                if (stages.recommendation() == null) {
                    yield "Next: wait while the AI scores the interview.";
                }
                yield switch (stages.recommendation()) {
                    case ADVANCE -> "Next: the AI interview recommends ADVANCE. Choose an interviewer and "
                            + lower(forward) + ".";
                    case REJECT -> "Next: the AI interview recommends REJECT. Reject, or advance with a reason"
                            + " (saved as an override).";
                    case BORDERLINE -> "Next: the AI interview is BORDERLINE, so it is your call. Read the evidence,"
                            + " then " + lower(forward) + " or reject.";
                };
            }
        };
    }

    private static String humanRound(BookingLinks.Line booking, String forward) {
        if (booking != null && booking.state().name().equals("OPEN")) {
            return "Next: wait for the candidate to book a time with " + booking.interviewer()
                    + ", or share the booking link.";
        }
        if (booking != null && booking.state().name().equals("BOOKED")) {
            return "Next: interview with " + booking.interviewer() + " on " + booking.when()
                    + ". After it, " + lower(forward) + " with your notes, or reject.";
        }
        return "Next: after the round, " + lower(forward) + " with your notes, or reject.";
    }

    /** "Move to Round 2: Deal review", from the first forward move; "Move on" if there is none. */
    static String forward(MoveStage.Options stages, RoundPlan plan, Labels labels) {
        return stages.moves().stream().map(MoveStage.Option::to).filter(to -> to != Stage.REJECTED).findFirst()
                .map(to -> "Move to " + labels.stage(to, plan)).orElse("Move on");
    }

    private static String lower(String text) {
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    /** Applied → Screened → Round 1 … Round n → Offer → Hired, with Rejected as an off-ramp from where they left. */
    static List<Step> timeline(Stage stage, RoundPlan plan, List<StageEvent.Logged> history, Labels labels) {
        Stage at = stage;
        boolean rejected = stage == Stage.REJECTED;
        if (rejected) {
            at = history.stream().map(StageEvent.Logged::event).filter(e -> e.to() == Stage.REJECTED)
                    .reduce((first, second) -> second).map(StageEvent::from).orElse(Stage.APPLIED);
        }
        int rounds = Math.max(plan == null ? 0 : plan.size(), at.roundNumber());
        List<Stage> path = new ArrayList<>(List.of(Stage.APPLIED, Stage.SCREENED));
        for (int n = 1; n <= rounds; n++) {
            path.add(Stage.round(n));
        }
        path.add(Stage.OFFER);
        path.add(Stage.HIRED);
        int current = path.indexOf(at);
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < path.size() && (!rejected || i <= current); i++) {
            String state = i < current ? "done" : i == current ? (rejected ? "done" : "current") : "todo";
            steps.add(new Step(labels.stage(path.get(i), plan), state));
        }
        if (rejected) {
            steps.add(new Step("Rejected", "off")); // the off-ramp, from the stage they left
        }
        return steps;
    }
}
