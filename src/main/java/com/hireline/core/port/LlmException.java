package com.hireline.core.port;

/** The LLM call itself failed (provider error, missing canned answer, ...). */
public class LlmException extends RuntimeException {

    public LlmException(String message) {
        super(message);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
