package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.candidate.Stage;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.manager.ManagerTurn;

/** The hiring manager's chat and decisions, and their private link per goal. */
public interface ManagerRepository {

    String token(long goalId);

    Optional<Long> goalForToken(String token);

    /** Empty when the assistant is still answering an earlier message on this goal (one at a time). */
    Optional<ManagerTurn> startTurn(long goalId, String message);

    Optional<ManagerTurn> findTurn(long id);

    /** Oldest first. */
    List<ManagerTurn> turns(long goalId);

    void finishTurn(long id, ManagerTurn.Status status, String answer, String error, String trace, String promptVersion,
                    String model, java.util.Collection<Long> candidateIds);

    /**
     * "Delete my data": every turn whose tools returned this candidate, or whose message or answer names them, loses
     * its message, answer and trace.
     */
    int forget(long candidateId, long goalId, String name);

    /** At startup: a turn the restart cut off is FAILED, so the manager can ask again. */
    int failInterrupted();

    /** Empty when the same proposal is already waiting. */
    Optional<ManagerDecision> propose(long goalId, long candidateId, long turnId, ManagerDecision.Kind decision, String reason,
                                      Stage forStage);

    Optional<ManagerDecision> findDecision(long id);

    List<ManagerDecision> decisions(long goalId);

    List<ManagerDecision> decisionsFor(long candidateId);

    /**
     * PROPOSED → CONFIRMED with the manager's reason; false if decided already, or if the candidate left the stage or
     * made any move (a reject and undo too) since it was proposed.
     */
    boolean confirm(long id, String reason);

    /** Waiting proposals on this goal whose candidate moved since (any stage event) become STALE. */
    int markMovedStale(long goalId);

    /** The manager's newest confirmed decision that still stands: the candidate has not moved since it was proposed. */
    Optional<ManagerDecision> standing(long candidateId);

    /** PROPOSED → DISMISSED or STALE. */
    boolean close(long id, ManagerDecision.Status status);
}
