package com.hireline.app.candidate;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.hireline.core.port.CandidateRepository;

/**
 * At startup, finishes screening work a restart interrupted: candidates left "reading" (no job can be
 * running yet, so that state is stale) and candidates without a score against the current approved profile.
 * ScreenCandidate only asks the AI for missing criteria, so up-to-date facts cost nothing to re-score.
 *
 * <p>FAILED candidates are left alone: a failure is often permanent (bad key, provider down), and retrying
 * on every restart would spend money in a loop. Approving a new profile version retries them.
 *
 * <p>Assumes one app instance. With several, each would run this; harmless but wasteful.
 */
@Component
public class CatchUpScreening {

    private static final Logger log = LoggerFactory.getLogger(CatchUpScreening.class);

    private final CandidateRepository candidates;
    private final ScreenCandidate screener;

    public CatchUpScreening(CandidateRepository candidates, ScreenCandidate screener) {
        this.candidates = candidates;
        this.screener = screener;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        run();
    }

    /** @return how many candidates were sent for screening */
    public int run() {
        List<Long> ids = candidates.findNeedingScreening();
        if (!ids.isEmpty()) {
            log.info("Catch-up: re-screening {} candidate(s) stuck or without a current score", ids.size());
        }
        ids.forEach(screener::screenInBackground);
        return ids.size();
    }
}
