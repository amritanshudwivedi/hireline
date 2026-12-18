package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.interviewer.Interviewer;

public interface InterviewerRepository {

    /** Offered for new rounds, by name. */
    List<Interviewer> findActive();

    Optional<Interviewer> find(long id);
}
