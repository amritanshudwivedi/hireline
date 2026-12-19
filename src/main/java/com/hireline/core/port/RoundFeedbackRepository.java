package com.hireline.core.port;

import java.util.List;
import java.util.Set;

import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;

public interface RoundFeedbackRepository {

    RoundFeedback add(long candidateId, Stage forStage, Long interviewerId, String feedback);

    /** Newest first. */
    List<RoundFeedback> findByCandidate(long candidateId);

    /**
     * For a goal's board: the candidates with feedback for the round they are in now, saved since they last
     * entered it (an undo back into a round starts it again).
     */
    Set<Long> feedbackInCurrentRound(long goalId);
}
