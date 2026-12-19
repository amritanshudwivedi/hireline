package com.hireline.core.port;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;

public interface RoundFeedbackRepository {

    RoundFeedback add(long candidateId, Stage forStage, Long interviewerId, String feedback);

    /** Newest first. */
    List<RoundFeedback> findByCandidate(long candidateId);

    /** For a goal's board: which rounds each candidate has feedback for. */
    Map<Long, Set<Stage>> roundsWithFeedback(long goalId);
}
