package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.interviewer.Interviewer;

public interface InterviewerRepository {

    /** Offered for new rounds, by name. */
    List<Interviewer> findActive();

    Optional<Interviewer> find(long id);

    /** Everyone, active first (the Interviewers page). */
    List<Interviewer> findAll();

    /** The active interviewer whose private link this is (an inactive one's link opens nothing). */
    Optional<Interviewer> findByToken(String token);

    /** Candidates now in a human round this interviewer was picked for (on the move into it). */
    List<Long> candidatesInTheirRounds(long interviewerId);
}
