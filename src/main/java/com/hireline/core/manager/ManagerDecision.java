package com.hireline.core.manager;

import java.time.Instant;

import com.hireline.core.candidate.Stage;

/**
 * The hiring manager's shortlist or pass on a candidate (table manager_decision). The assistant only proposes it;
 * the manager confirms it with their reason. It is a recorded decision for the recruiter, not a stage move.
 */
public record ManagerDecision(long id, long goalId, long candidateId, Long turnId, Kind decision, String reason,
                              Status status, Stage forStage, Instant createdAt, Instant decidedAt) {

    public enum Kind {
        SHORTLIST("shortlisted"), PASS("passed on");

        private final String verb;

        Kind(String verb) {
            this.verb = verb;
        }

        public String verb() {
            return verb;
        }
    }

    public enum Status { PROPOSED, CONFIRMED, DISMISSED, STALE }

    public static final int MAX_REASON = 500;

    /**
     * Who the manager decides on: a finalist, in the last round of their plan with that round's feedback in (the
     * interviewer's verdict or the recruiter's note), so every round has had its say. Earlier on, interviewers give
     * verdicts and the recruiter moves people; the manager's shortlist is for the offer.
     *
     * @param planRounds the size of the round plan the candidate is pinned to (0 before round 1)
     */
    public static boolean finalist(Stage stage, int planRounds, boolean feedbackIn) {
        return planRounds > 0 && stage.isRound() && stage.roundNumber() == planRounds && feedbackIn;
    }

    /** Who the manager can ask about: in the process and not past it (not rejected, offered or hired). */
    public static boolean decidable(Stage stage) {
        return stage != Stage.REJECTED && stage != Stage.OFFER && stage != Stage.HIRED;
    }
}
