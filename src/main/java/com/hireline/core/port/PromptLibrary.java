package com.hireline.core.port;

public interface PromptLibrary {

    /** Loads prompt {@code name} at exactly {@code version}; fails if it does not exist. */
    Prompt load(String name, String version);
}
