package com.hireline.core.candidate;

import java.time.Instant;
import java.util.List;

/**
 * A question a candidate asked about the job on their Q&A page (step 11). The AI answers only from approved
 * sources and cites them, or passes the question to the recruiter, who replies by email.
 */
public record CandidateQuestion(long id, long candidateId, String question, Status status, String answer,
                                List<String> sources, String reason, String promptVersion, String model,
                                Instant createdAt, Instant answeredAt) {

    public static final int MAX_LENGTH = 500;
    /** Per candidate: enough for real questions, not a free chatbot. */
    public static final int MAX_QUESTIONS = 20;
    public static final int MAX_ANSWER = 1200;
    /** The recruiter's own reply, typed on the candidate page or the Questions page. */
    public static final int MAX_RECRUITER_REPLY = 2000;

    public enum Status {
        /** The AI is writing the answer (in the background). */
        ANSWERING,
        ANSWERED,
        /** The sources do not answer it (salary, policy, …): the recruiter replies by email. */
        FOR_RECRUITER,
        /**
         * The recruiter replied: typed in the app (the answer is saved and emailed to the candidate), or from their own
         * mail and marked replied (no answer saved).
         */
        RECRUITER_REPLIED
    }

    public CandidateQuestion {
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}
