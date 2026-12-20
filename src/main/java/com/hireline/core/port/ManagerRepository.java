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
                    String model);

    /** At startup: a turn the restart cut off is FAILED, so the manager can ask again. */
    int failInterrupted();

    /** Empty when the same proposal is already waiting. */
    Optional<ManagerDecision> propose(long goalId, long candidateId, long turnId, ManagerDecision.Kind decision, String reason);

    Optional<ManagerDecision> findDecision(long id);

    List<ManagerDecision> decisions(long goalId);

    List<ManagerDecision> decisionsFor(long candidateId);

    /** PROPOSED → CONFIRMED with the manager's reason and the stage the candidate was in; false if decided already. */
    boolean confirm(long id, String reason, Stage forStage);

    /** PROPOSED → DISMISSED or STALE. */
    boolean close(long id, ManagerDecision.Status status);
}
