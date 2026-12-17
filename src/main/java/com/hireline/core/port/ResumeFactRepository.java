package com.hireline.core.port;

import java.util.List;

import com.hireline.core.resume.ResumeFact;

public interface ResumeFactRepository {

    /**
     * Adds facts for criteria the candidate has none for yet. Existing facts are never changed
     * (design rule 2: pull facts once); a fact for an already-known criterion is ignored.
     */
    void addMissing(long candidateId, List<ResumeFact> facts);

    List<ResumeFact> findByCandidate(long candidateId);
}
