package com.hireline.core.interview;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * The generic skeleton every AI interview follows, whatever the role. Code owns it; the interview spec only
 * says what happens in each part, and the AI only phrases each line.
 * The part follows from how many messages the candidate has sent, so the conversation always moves through
 * exploring, two challenges and a close, whatever the candidate says. Finish unlocks once CHALLENGE_1 starts.
 */
public enum InterviewStage {
    OPENING,
    EXPLORE,
    CHALLENGE_1,
    CHALLENGE_2,
    CLOSE;

    /** Names used before step 5c, still found in saved transcripts and in rubric file sales-role-play.v2. */
    private static final Map<String, InterviewStage> OLD_NAMES = Map.of(
            "DISCOVERY", EXPLORE,
            "OBJECTION_PRICE", CHALLENGE_1,
            "OBJECTION_TIMING", CHALLENGE_2,
            "CLOSING", CLOSE);

    /** The parts a spec describes and a skill can be tested in (the opening line is scripted). */
    public static final List<InterviewStage> PARTS = List.of(EXPLORE, CHALLENGE_1, CHALLENGE_2, CLOSE);

    /** Reads a current or pre-5c name, so old transcripts and the v2 rubric still load unchanged. */
    @JsonCreator
    public static InterviewStage of(String name) {
        String key = name.strip().toUpperCase(Locale.ROOT);
        InterviewStage old = OLD_NAMES.get(key);
        return old != null ? old : valueOf(key);
    }

    /** The part of the AI's reply after the candidate's n-th message (n ≥ 1), for a 10-turn interview. */
    public static InterviewStage afterCandidateMessage(int n, int maxTurns) {
        double progress = (double) n / maxTurns;
        if (progress <= 0.3) {
            return EXPLORE;
        }
        if (progress <= 0.5) {
            return CHALLENGE_1;
        }
        if (progress <= 0.7) {
            return CHALLENGE_2;
        }
        return CLOSE;
    }
}
