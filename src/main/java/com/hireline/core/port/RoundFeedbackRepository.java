package com.hireline.core.port;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.RoundSummary;
import com.hireline.core.candidate.Stage;

public interface RoundFeedbackRepository {

    /** Typed in by the recruiter for the interviewer. */
    RoundFeedback add(long candidateId, Stage forStage, Long interviewerId, String feedback);

    /** From the interviewer's own page; SUMMARIZING when there is a transcript for the AI to summarize. */
    RoundFeedback addFromInterviewer(long candidateId, Stage forStage, long interviewerId, HireVerdict verdict,
                                     String notes, String transcript);

    Optional<RoundFeedback> find(long id);

    /** SUMMARIZING → DONE; false if it was not summarizing any more. */
    boolean saveSummary(long id, RoundSummary summary, String promptVersion, String model);

    /** SUMMARIZING → FAILED. */
    boolean markSummaryFailed(long id, String error);

    /** Left SUMMARIZING by a restart. */
    List<Long> findSummarizing();

    /** Newest first. */
    List<RoundFeedback> findByCandidate(long candidateId);

    /**
     * For a goal's board: the candidates with feedback for the round they are in now, saved since they last
     * entered it (an undo back into a round starts it again).
     */
    Set<Long> feedbackInCurrentRound(long goalId);
}
