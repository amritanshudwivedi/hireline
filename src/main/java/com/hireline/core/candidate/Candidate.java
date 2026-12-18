package com.hireline.core.candidate;

import java.time.Instant;

/**
 * A person applying to a goal, with their resume as text.
 * For an upload, name starts as the file name and is replaced by the name the AI reads from the resume;
 * for an application it is what the candidate typed.
 *
 * @param accessToken private key in the candidate's "delete my data" link; never shown to recruiters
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
        CandidateSource source,
        String accessToken,
        Instant createdAt) {
}
