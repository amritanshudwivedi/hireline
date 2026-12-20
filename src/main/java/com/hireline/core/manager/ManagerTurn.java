package com.hireline.core.manager;

import java.time.Instant;

/** One message from the hiring manager and the assistant's answer (table manager_turn). */
public record ManagerTurn(long id, long goalId, String message, Status status, String answer, String error,
                          String promptVersion, String model, Instant createdAt, Instant answeredAt) {

    public enum Status { ANSWERING, DONE, FAILED }

    /** The manager's message: one at a time, short, never an instruction to the AI. */
    public static final int MAX_MESSAGE = 500;
}
