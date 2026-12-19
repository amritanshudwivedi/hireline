package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.candidate.CandidateQuestion;

public interface CandidateQuestionRepository {

    /**
     * Adds a question being answered, unless one is still being answered or the candidate has asked
     * {@link CandidateQuestion#MAX_QUESTIONS} already (checked in the same statement, so two sends at once cannot
     * both pass).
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

    /** FOR_RECRUITER → RECRUITER_REPLIED, for this candidate's question only. */
    boolean recruiterReplied(long candidateId, long id);
}
