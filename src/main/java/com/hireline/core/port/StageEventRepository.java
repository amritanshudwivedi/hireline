package com.hireline.core.port;

import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;

/** Append-only audit of stage moves (design rule 4). */
public interface StageEventRepository {

    /** @param from null when the candidate first enters the pipeline */
    void record(long candidateId, Stage from, Stage to, Actor actor, String reason);
}
