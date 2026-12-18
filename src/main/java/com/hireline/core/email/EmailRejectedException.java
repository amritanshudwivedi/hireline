package com.hireline.core.email;

/** The mail server refused this one email for good (e.g. no such address). Retrying will not help. */
public class EmailRejectedException extends RuntimeException {

    public EmailRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
