package com.hireline.core.port;

import java.util.List;
import java.util.Optional;

import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;

/** Append-only audit of stage moves (design rule 4). */
public interface StageEventRepository {

    void record(StageEvent event);

    /** Oldest first. */
    List<StageEvent.Logged> findByCandidate(long candidateId);

    /** For a rejected candidate: the stage of their latest rejection's from_stage, to undo it. */
    Optional<Stage> rejectedFrom(long candidateId);
}
