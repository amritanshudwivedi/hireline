package com.hireline.app.interview;

import org.springframework.stereotype.Service;

import com.hireline.core.candidate.Candidate;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.port.RubricLibrary;
import com.hireline.core.profile.RoleProfile;

/**
 * Which interview spec applies: a role profile's own (drafted by the AI, approved by a recruiter), or the
 * built-in default for versions from before step 5c, the same way a missing round plan means the default plan.
 *
 * <p>An interview records the spec it used in {@code rubric_version}: either a built-in file's name
 * ("sales-role-play.v3") or "profile-v&lt;N&gt;", the candidate's goal's profile version N. Approved versions
 * never change, so an interview always reads back exactly the spec it ran with.
 */
@Service
public class InterviewSpecs {

    static final String PROFILE_PREFIX = "profile-v";

    private final RubricLibrary library;
    private final InterviewSettings settings;
    private final RoleProfileRepository profiles;
    private final CandidateRepository candidates;

    public InterviewSpecs(RubricLibrary library, InterviewSettings settings, RoleProfileRepository profiles,
                          CandidateRepository candidates) {
        this.library = library;
        this.settings = settings;
        this.profiles = profiles;
        this.candidates = candidates;
    }

    /** The built-in spec new profiles fall back to, and the shape the AI's drafts follow. */
    public InterviewSpec defaultSpec() {
        return library.load(settings.rubricVersion());
    }

    /** The spec this profile version uses: its own, or the default. */
    public InterviewSpec forProfile(RoleProfile profile) {
        return profile.interviewSpec() == null ? defaultSpec()
                : profile.interviewSpec().withVersion(PROFILE_PREFIX + profile.version());
    }

    /** What a new interview records, so it reads back the same spec later. */
    public String versionFor(RoleProfile profile) {
        return forProfile(profile).version();
    }

    /** The spec an interview ran with. */
    public InterviewSpec forInterview(Interview interview) {
        String version = interview.rubricVersion();
        if (!version.startsWith(PROFILE_PREFIX)) {
            return library.load(version);
        }
        int profileVersion = Integer.parseInt(version.substring(PROFILE_PREFIX.length()));
        Candidate candidate = candidates.find(interview.candidateId())
                .orElseThrow(() -> new IllegalStateException("Interview " + interview.id() + " has no candidate"));
        RoleProfile profile = profiles.find(candidate.goalId(), profileVersion)
                .orElseThrow(() -> new IllegalStateException("No profile v" + profileVersion + " for interview " + interview.id()));
        if (profile.interviewSpec() == null) {
            throw new IllegalStateException("Profile v" + profileVersion + " has no interview spec");
        }
        return profile.interviewSpec().withVersion(version);
    }
}
