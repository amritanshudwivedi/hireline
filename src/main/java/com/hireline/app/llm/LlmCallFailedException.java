package com.hireline.app.llm;

import java.util.List;

/** Every attempt failed; the caller should mark its item as failed. */
public class LlmCallFailedException extends RuntimeException {

    public LlmCallFailedException(String promptName, List<String> attemptFailures) {
        super("AI call '" + promptName + "' failed after " + attemptFailures.size() + " attempts: "
                + String.join(" | ", attemptFailures));
    }
}
