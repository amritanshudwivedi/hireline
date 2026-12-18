package com.hireline.core.email;

/**
 * The mail server cannot take any email right now (down, unreachable, login rejected, "try later").
 * The sender stops and tries again later; the other queued emails do not use up an attempt.
 */
public class EmailServerUnavailableException extends RuntimeException {

    public EmailServerUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
