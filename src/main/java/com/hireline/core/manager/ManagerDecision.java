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

    /** Who the manager can decide on: in the process and not past it (not rejected, offered or hired). */
    public static boolean decidable(Stage stage) {
        return stage != Stage.REJECTED && stage != Stage.OFFER && stage != Stage.HIRED;
    }
}
