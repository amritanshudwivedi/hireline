package com.hireline.core.agent;

import java.time.Instant;

/**
 * An action the agent proposes for the recruiter to approve. {@code what} is written by code, {@code why} by the AI.
 * A relaxation has a criterion; a reminder has a candidate.
 */
public record AgentAction(long id, long runId, long goalId, Kind kind, String criterion, Long candidateId,
                          String what, String why, Status status, String result, Instant createdAt, Instant decidedAt) {

    public enum Kind {
        /** Start a profile draft with a must-have as a nice-to-have (the recruiter approves the draft too). */
        RELAX_MUST_HAVE,
        /** Send a new AI interview invite to a candidate whose last one expired unopened. */
        INVITE_REMINDER
    }

    public enum Status { PROPOSED, APPROVED, DISMISSED, STALE }

    /** What the agent wants to propose, before it is saved. */
    public record Proposal(Kind kind, String criterion, Long candidateId, String what, String why) {
    }
}
