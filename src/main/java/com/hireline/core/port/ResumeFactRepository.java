package com.hireline.core.port;

import java.util.List;

import com.hireline.core.resume.ResumeFact;

public interface ResumeFactRepository {

    /** Replaces every fact of the candidate (a re-read starts clean). */
    void replaceAll(long candidateId, List<ResumeFact> facts);

    List<ResumeFact> findByCandidate(long candidateId);
}
