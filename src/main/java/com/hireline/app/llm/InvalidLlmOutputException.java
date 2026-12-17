package com.hireline.app.llm;

/** The LLM answered, but not in the expected shape, even after normalizing. */
public class InvalidLlmOutputException extends RuntimeException {

    public InvalidLlmOutputException(String message) {
        super(message);
    }
}
