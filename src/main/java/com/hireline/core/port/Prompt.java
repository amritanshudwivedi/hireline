package com.hireline.core.port;

/** A versioned prompt loaded from src/main/resources/prompts/. */
public record Prompt(String name, String version, String text) {
}
