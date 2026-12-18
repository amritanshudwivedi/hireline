package com.hireline.app.interview;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.interview.ScoringStatus;
import com.hireline.core.port.InterviewRepository;

/**
 * Enforces time limits when nobody is on the page (a candidate who closes the tab still gets scored),
 * and at startup finishes buyer replies and scoring that a restart interrupted.
 */
@Component
public class InterviewKeeper {

    private static final Logger log = LoggerFactory.getLogger(InterviewKeeper.class);

    private final InterviewRepository interviews;
    private final InterviewSession session;
    private final BuyerTurn buyer;
    private final ScoreInterview scorer;
    private final InterviewSettings settings;

    public InterviewKeeper(InterviewRepository interviews, InterviewSession session, BuyerTurn buyer,
                           ScoreInterview scorer, InterviewSettings settings) {
        this.interviews = interviews;
        this.session = session;
        this.buyer = buyer;
        this.scorer = scorer;
        this.settings = settings;
    }

    @Scheduled(fixedDelayString = "${hireline.interview.check-every:60s}")
    public void enforceLimits() {
        int expired = interviews.expireUnused();
        if (expired > 0) {
            log.info("{} unused interview link(s) expired", expired);
        }
        interviews.findOverTime(settings.maxDuration()).forEach(interview -> session.end(interview, EndedBy.TIME_LIMIT));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void resumeInterrupted() {
        for (Interview interview : interviews.findInterrupted()) {
            if (interview.scoringStatus() == ScoringStatus.SCORING) {
                scorer.scoreInBackground(interview.id());
            } else if (interview.status() == InterviewStatus.IN_PROGRESS && interview.awaitingBuyer()) {
                buyer.replyInBackground(interview.id());
            }
        }
    }
}
