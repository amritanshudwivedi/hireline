package com.hireline.core.candidate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import com.hireline.core.interview.Decision;

/**
 * One line of the audit (design rule 4).
 *
 * @param reason          why; for moves into human rounds and OFFER it may hold the round notes instead
 * @param recommendation  the AI interview's recommendation at the time, when it applied to this move
 * @param interviewerId   who runs the round the candidate moved into (human rounds only)
 * @param source          MANUAL (a person in the app) or AGENT (Phase 7); null on rows written before Phase 5b
 */
public record StageEvent(long candidateId, Stage from, Stage to, Actor actor, String reason, Decision recommendation,
                         boolean overridesRecommendation, Long interviewerId, Source source) {

    public enum Source {
        MANUAL, AGENT
    }

    /** A candidate entering the pipeline (upload or application). */
    public static StageEvent entry(long candidateId, Actor actor, String reason) {
        return new StageEvent(candidateId, null, Stage.APPLIED, actor, reason, null, false, null, Source.MANUAL);
    }

    /** As read back for the history, with the interviewer's name. */
    public record Logged(StageEvent event, String interviewerName, String interviewerRole, Instant at) {

        /** For display, in the server's time zone. */
        public LocalDateTime localTime() {
            return LocalDateTime.ofInstant(at, ZoneId.systemDefault());
        }
    }
}
