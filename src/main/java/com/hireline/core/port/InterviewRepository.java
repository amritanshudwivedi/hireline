package com.hireline.core.port;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.hireline.core.interview.Decision;
import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.RoundOneSummary;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.interview.TranscriptTurn;

/**
 * Interviews. State changes are guarded updates (WHERE status = ...), so a double click or two
 * requests at once cannot start an interview twice or send two messages at once.
 * Time limits use the database clock.
 */
public interface InterviewRepository {

    Interview create(long candidateId, String token, String rubricVersion, Duration validFor);

    Optional<Interview> findByToken(String token);

    Optional<Interview> find(long id);

    /** Newest first. */
    List<Interview> findByCandidate(long candidateId);

    /**
     * The rule's decision on each candidate's latest interview, for a goal's candidate board. A candidate whose
     * latest interview is not scored yet (a re-invite) is left out: no recommendation until it is.
     */
    Map<Long, Decision> latestDecisions(long goalId);

    /** A Round 1 candidate whose latest invite expired before they opened it. */
    record ExpiredInvite(long candidateId, java.time.Instant expiredAt) {
    }

    /**
     * For the pipeline agent: candidates of this goal still in ROUND_1 whose latest interview was never started
     * and whose link has expired (swept to EXPIRED, or PENDING past its time). Oldest expiry first.
     */
    List<ExpiredInvite> expiredUnopened(long goalId);

    /** PENDING → IN_PROGRESS with the buyer's opening line, if the link has not expired. */
    boolean start(long id, TranscriptTurn opening);

    /** Takes the candidate's turn: appends the message and marks the buyer busy, only if IN_PROGRESS and not busy. */
    boolean addCandidateMessage(long id, TranscriptTurn message);

    /** Appends the buyer's reply and frees the candidate to answer, only while a reply is awaited (so never twice). */
    void addBuyerReply(long id, TranscriptTurn reply);

    /** True if the interview started longer ago than the limit (database clock). */
    boolean isOverTime(long id, Duration limit);

    /** IN_PROGRESS → COMPLETED and SCORING. False if it was not in progress (already ended). */
    boolean complete(long id, EndedBy endedBy);

    void saveScoring(long id, List<SkillScore> scores, RoundOneSummary summary, Decision decision,
                     List<String> reasons, boolean manipulationSuspected, String manipulationNote,
                     String promptVersion, String model);

    /** manipulationNote: code's own phrase check, which still flags the interview when scoring fails; may be null. */
    void markScoringFailed(long id, String error, String manipulationNote);

    /** FAILED → SCORING. False if scoring had not failed. */
    boolean restartFailedScoring(long id);

    /** PENDING past its expiry → EXPIRED. Returns how many. */
    int expireUnused();

    /** IN_PROGRESS interviews older than the time limit (database clock). */
    List<Interview> findOverTime(Duration limit);

    /** In progress with no answers when the time ran out → EXPIRED. */
    void markExpired(long id);

    /**
     * The candidate left round 1 (a forward move or a reject): their unused or unfinished interview is closed
     * (PENDING or IN_PROGRESS → EXPIRED, marked as closed by a move), so the link no longer starts or takes messages.
     * Returns how many.
     */
    int closeOpen(long candidateId);

    /**
     * An undo back into round 1: the candidate's latest interview, if a move closed it (never one that ended on its
     * own), opens again as it was
     * (PENDING if never started and its link is still valid, else IN_PROGRESS; the time limit still runs from its
     * start, so one past it is ended and scored as usual). If the candidate's message was waiting for the buyer, it
     * waits again. Returns the reopened interview's id.
     */
    Optional<Long> reopenClosed(long candidateId);

    /** For the startup catch-up: replies or scoring that a restart interrupted. */
    List<Interview> findInterrupted();
}
