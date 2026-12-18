package com.hireline.app.candidate;

import org.springframework.stereotype.Service;

import com.hireline.app.InvalidInputException;
import com.hireline.core.port.CandidateRepository;

/**
 * The recruiter has the AI read a failed resume again. The startup catch-up skips FAILED candidates
 * on purpose (a bad key would be paid for on every restart), so this is the way back.
 */
@Service
public class RetryScreening {

    private final CandidateRepository candidates;
    private final ScreenCandidate screener;

    public RetryScreening(CandidateRepository candidates, ScreenCandidate screener) {
        this.candidates = candidates;
        this.screener = screener;
    }

    public void retry(long candidateId) {
        if (!candidates.restartFailedScreening(candidateId)) {
            throw new InvalidInputException("Only a failed reading can be tried again.");
        }
        screener.screenInBackground(candidateId);
    }
}
