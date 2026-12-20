package com.hireline.core.port;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.candidate.Stage;
import com.hireline.core.profile.PlanInUse;
import com.hireline.core.scoring.RankedCandidate;

public interface CandidateRepository {

    /** Saves a new candidate at stage APPLIED, waiting for the AI to read the resume. */
    default Candidate create(long goalId, String name, String email, String resumeFile, String resumeText) {
        return create(goalId, name, email, resumeFile, resumeText, CandidateSource.UPLOAD);
    }

    Candidate create(long goalId, String name, String email, String resumeFile, String resumeText,
                     CandidateSource source);

    Optional<Candidate> findByAccessToken(String token);

    /** True if the goal already has a candidate with this email, from any source (case ignored). */
    boolean existsByEmail(long goalId, String email);

    /** Deletes the candidate and, through the foreign keys, their facts, scores, emails and stage events. */
    void delete(long id);

    Optional<Candidate> find(long id);

    /** Newest first. */
    List<Candidate> findByGoal(long goalId);

    /**
     * The ranking: all must-haves met first, then highest score; candidates without a score
     * against this profile version come last. One page of it.
     */
    List<RankedCandidate> findRanked(long goalId, int profileVersion, int limit, int offset);

    int countByGoal(long goalId);

    /** People now in HIRED, per goal (counted as the dashboard counts hires); a goal with none is left out. */
    Map<Long, Integer> countHiredPerGoal();

    /** Moves the candidate only if they are still at {@code from}, so a double click or a stale page moves no one. */
    boolean moveStage(long id, Stage from, Stage to);

    /** SCREENED → ROUND_1, pinning the round plan they will follow from now on. Same guard as moveStage. */
    boolean enterRoundOne(long id, int planVersion, PlanInUse.Source planSource);

    /**
     * Candidates to re-screen at startup: stuck "reading" from before a restart, or read but
     * not scored against their goal's latest approved version. FAILED ones are not included.
     */
    List<Long> findNeedingScreening();

    /** The AI is reading (again), e.g. for a criterion added in a new profile version. */
    void markFactsExtracting(long id);

    void markFactsDone(long id, String name);

    void markFactsFailed(long id, String error);

    /** FAILED → EXTRACTING, clearing the error. False if the candidate was not FAILED. */
    boolean restartFailedScreening(long id);
}
