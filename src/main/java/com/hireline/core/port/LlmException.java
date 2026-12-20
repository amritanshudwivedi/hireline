package com.hireline.core.port;

/** The LLM call itself failed (provider error, missing canned answer, ...). */
public class LlmException extends RuntimeException {

    /** What the provider billed for a reply we could not use (cut off, empty); null when nothing was billed. */
    private final transient LlmResponse billed;

    public LlmException(String message) {
        this(message, (LlmResponse) null);
    }

    public LlmException(String message, LlmResponse billed) {
        super(message);
        this.billed = billed;
    }

    public java.util.Optional<LlmResponse> billed() {
        return java.util.Optional.ofNullable(billed);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
        this.billed = null;
    }
}
