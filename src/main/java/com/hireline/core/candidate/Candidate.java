package com.hireline.core.candidate;

import java.time.Instant;

import com.hireline.core.profile.PlanInUse;

/**
 * A person applying to a goal, with their resume as text.
 * For an upload, name starts as the file name and is replaced by the name the AI reads from the resume;
 * for an application it is what the candidate typed.
 *
 * @param accessToken      private key in the candidate's "delete my data" link; never shown to recruiters
 * @param roundPlanVersion the role profile version whose round plan the candidate follows; set when they enter
 *                         round 1, so a later plan never changes their remaining rounds. Null before that.
 * @param roundPlanSource  whether that plan is the version's own or the default (version approved before plans)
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
        Integer roundPlanVersion,
        PlanInUse.Source roundPlanSource,
        Instant createdAt) {
}
