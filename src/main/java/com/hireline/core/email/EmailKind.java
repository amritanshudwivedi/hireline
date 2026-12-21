package com.hireline.core.email;

/** Each kind has a template file: email/<kind in lower-kebab-case>.txt. */
public enum EmailKind {
    THANK_YOU,
    INTERVIEW_INVITE,
    NEXT_ROUND,
    REJECTION,
    /** The candidate booked a human round (step 8). For that round: a move cancels it if it has not gone yet. */
    BOOKING_CONFIRMED,
    /** Book a time: queued with the next-round email, cancelled when the candidate books or moves. */
    BOOKING_REMINDER,
    /**
     * To the interviewer, not the candidate: a candidate booked (or moved) a time with them, with the link to their
     * own page. For that round, like the confirmation: a move cancels it if it has not gone yet.
     */
    INTERVIEWER_BOOKING,
    /**
     * To the recruiter, not the candidate: the AI passed a candidate's question on (step 11). About the candidate, so it
     * sits on their page; not for a stage.
     */
    RECRUITER_QUESTION,
    /** To the candidate: the recruiter's reply, typed in the app, to a question the AI passed on (step 11). */
    RECRUITER_REPLY,
    /** To the recruiter, not the candidate: the hiring manager shortlisted or passed on a candidate. About the candidate. */
    MANAGER_DECISION,
    /** To the candidate on a move into OFFER: we would like to make an offer, the recruiter will call. No terms. */
    OFFER,
    /** To the recruiter, not the candidate: an interviewer sent their verdict on a round. About the candidate. */
    INTERVIEWER_VERDICT,
    /** To the recruiter, not the candidate: a candidate's AI interview was scored. About the candidate. */
    INTERVIEW_SCORED;

    /** Sent because the candidate entered a stage; only valid while they are still there. */
    public boolean isStageEmail() {
        return this != THANK_YOU && this != RECRUITER_QUESTION && this != RECRUITER_REPLY && this != MANAGER_DECISION
                && this != INTERVIEWER_VERDICT && this != INTERVIEW_SCORED;
    }

    /** Goes to the candidate: only these carry the candidate's private links (Q&A, delete my data). */
    public boolean toCandidate() {
        return this != INTERVIEWER_BOOKING && this != RECRUITER_QUESTION && this != MANAGER_DECISION
                && this != INTERVIEWER_VERDICT && this != INTERVIEW_SCORED;
    }

    public String templateName() {
        return name().toLowerCase().replace('_', '-');
    }
}
