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
        this.unreachable = false;
    }

    public java.util.Optional<LlmResponse> billed() {
        return java.util.Optional.ofNullable(billed);
    }

    public LlmException(String message, Throwable cause) {
        this(message, cause, false);
    }

    /** True when the provider could not be reached or did not answer in time: retrying it at once rarely helps. */
    private final boolean unreachable;

    private LlmException(String message, Throwable cause, boolean unreachable) {
        super(message, cause);
        this.billed = null;
        this.unreachable = unreachable;
    }

    /** The provider could not be reached or timed out (a fallback is tried at once instead of a retry). */
    public static LlmException unreachable(String message, Throwable cause) {
        return new LlmException(message, cause, true);
    }

    public boolean isUnreachable() {
        return unreachable;
    }
}
