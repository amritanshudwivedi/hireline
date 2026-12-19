package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.agent.AgentAction;
import com.hireline.core.agent.AgentRun;

/** Agent runs and the actions they propose. */
public interface AgentRepository {

    /** A new RUNNING run; empty if one is already running on this goal (one at a time). */
    Optional<AgentRun> startRun(long goalId);

    Optional<AgentRun> findRun(long runId);

    /** The newest run on this goal, if any. */
    Optional<AgentRun> latestRun(long goalId);

    /** RUNNING → DONE or FAILED, with the trace (JSON array) and where the answers came from. */
    void finishRun(long runId, AgentRun.Status status, int steps, String stopReason, String summary, String traceJson,
                   String promptVersion, String model);

    /** At startup: runs a restart cut off are marked FAILED. */
    int failInterrupted();

    /** Saved as PROPOSED; empty if the same proposal is already waiting on this goal. */
    Optional<AgentAction> propose(long runId, long goalId, AgentAction.Proposal proposal);

    Optional<AgentAction> findAction(long actionId);

    /** Waiting first, then the latest decided ones; newest first within each. */
    List<AgentAction> recentActions(long goalId, int limit);

    /** PROPOSED → APPROVED, DISMISSED or STALE. False if it was not PROPOSED any more (a double click). */
    boolean decide(long actionId, AgentAction.Status status, String result);

    /** After an approval: APPROVED with what happened, or STALE with why nothing ran. */
    void settle(long actionId, AgentAction.Status status, String result);
}
