package com.hireline.core.candidate;

import java.time.Instant;

/**
 * A person applying to a goal, with their resume as text.
 * name starts as the file name and is replaced by the name the AI reads from the resume.
 */
public record Candidate(
        long id,
        long goalId,
        String name,
        String email,
        String resumeFile,
        String resumeText,
        Stage stage,
        AiFactsStatus aiFactsStatus,
        String aiFactsError,
        Instant createdAt) {
}
