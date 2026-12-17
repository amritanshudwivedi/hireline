package com.hireline.core.port;

/** The file could not be turned into text: wrong type, damaged, or a scanned image with no text. */
public class UnreadableResumeException extends RuntimeException {

    public UnreadableResumeException(String message) {
        super(message);
    }

    public UnreadableResumeException(String message, Throwable cause) {
        super(message, cause);
    }
}
