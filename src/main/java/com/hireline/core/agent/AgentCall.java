package com.hireline.core.agent;

import java.util.List;
import java.util.Set;

/**
 * One tool call the AI asked for. The tools are fixed and owned by code; the AI only names them, and a
 * proposal only by an option id a read tool gave it in this run.
 */
public record AgentCall(String tool, String option, String why, String summary) {

    public static final String GET_FORECAST = "get_forecast";
    public static final String GET_RELAX_OPTIONS = "get_relax_options";
    public static final String GET_EXPIRED_INVITES = "get_expired_invites";
    public static final String GET_BIGGEST_DROP = "get_biggest_drop";
    public static final String PROPOSE = "propose";
    public static final String FINISH = "finish";

    public static final Set<String> TOOLS = Set.of(GET_FORECAST, GET_RELAX_OPTIONS, GET_EXPIRED_INVITES, GET_BIGGEST_DROP,
            PROPOSE, FINISH);

    /** Code limits on a run (Phase 7): the AI cannot talk its way past them. */
    public static final int MAX_STEPS = 5;
    public static final int MAX_CALLS_PER_STEP = 8;
    public static final int MAX_PROPOSALS = 3;
    public static final int MAX_WHY = 300;
    public static final int MAX_SUMMARY = 500;

    /** The calls of one step, in order. */
    public record Step(List<AgentCall> calls) {
    }
}
