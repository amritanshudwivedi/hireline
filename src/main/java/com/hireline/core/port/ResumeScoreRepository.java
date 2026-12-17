package com.hireline.core.port;

import java.util.Optional;

import com.hireline.core.scoring.ResumeScore;

public interface ResumeScoreRepository {

    /** One score per candidate and profile version; scoring again replaces it. Older versions' scores are kept. */
    void save(long candidateId, int profileVersion, ResumeScore score);

    Optional<ResumeScore> find(long candidateId, int profileVersion);
}
