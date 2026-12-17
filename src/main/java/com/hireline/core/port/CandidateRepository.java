package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.candidate.Candidate;

public interface CandidateRepository {

    /** Saves a new candidate at stage APPLIED, waiting for the AI to read the resume. */
    Candidate create(long goalId, String name, String email, String resumeFile, String resumeText);

    Optional<Candidate> find(long id);

    /** Newest first. */
    List<Candidate> findByGoal(long goalId);

    void markFactsDone(long id, String name);

    void markFactsFailed(long id, String error);
}
