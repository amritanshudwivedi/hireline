package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.candidate.CandidateQuestion;

public interface CandidateQuestionRepository {

    /**
     * Adds a question being answered, unless one is still being answered or the candidate has asked
     * {@link CandidateQuestion#MAX_QUESTIONS} already. Two sends at once: only one is saved.
     */
    Optional<CandidateQuestion> add(long candidateId, String question);

    Optional<CandidateQuestion> find(long id);

    /** Oldest first. */
    List<CandidateQuestion> findByCandidate(long candidateId);

    List<CandidateQuestion> findAnswering();

    /** ANSWERING → ANSWERED; false if it was not being answered. */
    boolean answered(long id, String answer, List<String> sources, String promptVersion, String model);

    /** ANSWERING → FOR_RECRUITER; false if it was not being answered. */
    boolean forRecruiter(long id, String reason, String promptVersion, String model);

    /**
     * FOR_RECRUITER → RECRUITER_REPLIED, for this candidate's question only; false if it was not waiting for the
     * recruiter (already replied, or another candidate's).
     *
     * @param answer the reply typed in the app; null when the recruiter replied from their own mail
     */
    boolean recruiterReplied(long candidateId, long id, String answer);

    /** Every candidate's questions in this status, newest first (at most 200). */
    List<CandidateQuestion> findByStatus(CandidateQuestion.Status status);

    /** How many questions are in each status, across all candidates. */
    java.util.Map<CandidateQuestion.Status, Integer> countByStatus();
}
