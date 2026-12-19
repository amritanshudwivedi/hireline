package com.hireline.app.goal;

import java.util.List;

import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.ProfileDraft;

/**
 * What the AI returns: a proposed profile plus every gap it had to fill to propose it.
 * The assumptions are shown to the recruiter, so nothing is guessed silently.
 */
record AiProfileDraft(ProfileDraft profile, List<String> assumptions, JobDescription jobDescription) {

    AiProfileDraft {
        assumptions = List.copyOf(assumptions);
    }

    AiProfileDraft(ProfileDraft profile, List<String> assumptions) {
        this(profile, assumptions, null);
    }
}
