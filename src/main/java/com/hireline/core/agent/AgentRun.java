package com.hireline.core.agent;

import java.time.Instant;

/** One run of the pipeline agent on a goal. The trace (every tool call and result) is kept in the database. */
public record AgentRun(long id, long goalId, Status status, int steps, String stopReason, String summary,
                       String promptVersion, String model, Instant startedAt, Instant finishedAt) {

    public enum Status { RUNNING, DONE, FAILED }
}
