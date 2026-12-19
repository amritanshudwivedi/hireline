package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.agent.AgentAction;
import com.hireline.core.agent.AgentRun;
import com.hireline.core.port.AgentRepository;

/** One running run per goal and one waiting copy of a proposal are kept by unique indexes (V21), not by checks. */
@Repository
class JdbcAgentRepository implements AgentRepository {

    private final JdbcClient jdbc;

    JdbcAgentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<AgentRun> startRun(long goalId) {
        try {
            return Optional.of(jdbc.sql("INSERT INTO agent_run (goal_id) VALUES (:goalId) RETURNING *")
                    .param("goalId", goalId).query(this::run).single());
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<AgentRun> findRun(long runId) {
        return jdbc.sql("SELECT * FROM agent_run WHERE id = :id").param("id", runId).query(this::run).optional();
    }

    @Override
    public Optional<AgentRun> latestRun(long goalId) {
        return jdbc.sql("SELECT * FROM agent_run WHERE goal_id = :goalId ORDER BY started_at DESC, id DESC LIMIT 1")
                .param("goalId", goalId).query(this::run).optional();
    }

    @Override
    public void finishRun(long runId, AgentRun.Status status, int steps, String stopReason, String summary,
                          String traceJson, String promptVersion, String model) {
        jdbc.sql("""
                UPDATE agent_run SET status = :status, steps = :steps, stop_reason = :stopReason, summary = :summary,
                    trace = CAST(:trace AS jsonb), prompt_version = :promptVersion, model = :model, finished_at = now()
                WHERE id = :id AND status = 'RUNNING'
                """)
                .param("id", runId)
                .param("status", status.name())
                .param("steps", steps)
                .param("stopReason", stopReason)
                .param("summary", summary)
                .param("trace", traceJson)
                .param("promptVersion", promptVersion)
                .param("model", model)
                .update();
    }

    @Override
    public int failInterrupted() {
        return jdbc.sql("""
                UPDATE agent_run SET status = 'FAILED', stop_reason = 'Interrupted by a restart.', finished_at = now()
                WHERE status = 'RUNNING'
                """).update();
    }

    @Override
    public Optional<AgentAction> propose(long runId, long goalId, AgentAction.Proposal p) {
        try {
            return Optional.of(jdbc.sql("""
                    INSERT INTO agent_action (run_id, goal_id, kind, criterion, candidate_id, what, why)
                    VALUES (:runId, :goalId, :kind, :criterion, :candidateId, :what, :why)
                    RETURNING *
                    """)
                    .param("runId", runId)
                    .param("goalId", goalId)
                    .param("kind", p.kind().name())
                    .param("criterion", p.criterion())
                    .param("candidateId", p.candidateId())
                    .param("what", p.what())
                    .param("why", p.why())
                    .query(this::action)
                    .single());
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<AgentAction> findAction(long actionId) {
        return jdbc.sql("SELECT * FROM agent_action WHERE id = :id").param("id", actionId).query(this::action).optional();
    }

    @Override
    public List<AgentAction> recentActions(long goalId, int limit) {
        return jdbc.sql("""
                SELECT * FROM agent_action WHERE goal_id = :goalId
                ORDER BY (status = 'PROPOSED') DESC, coalesce(decided_at, created_at) DESC, id DESC
                LIMIT :limit
                """)
                .param("goalId", goalId)
                .param("limit", limit)
                .query(this::action)
                .list();
    }

    @Override
    public boolean decide(long actionId, AgentAction.Status status, String result) {
        return jdbc.sql("""
                UPDATE agent_action SET status = :status, result = :result, decided_at = now()
                WHERE id = :id AND status = 'PROPOSED'
                """)
                .param("id", actionId)
                .param("status", status.name())
                .param("result", result)
                .update() == 1;
    }

    @Override
    public void settle(long actionId, AgentAction.Status status, String result) {
        jdbc.sql("UPDATE agent_action SET status = :status, result = :result WHERE id = :id AND status = 'APPROVED'")
                .param("id", actionId)
                .param("status", status.name())
                .param("result", result)
                .update();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private AgentRun run(ResultSet rs, int row) throws SQLException {
        return new AgentRun(rs.getLong("id"), rs.getLong("goal_id"), AgentRun.Status.valueOf(rs.getString("status")),
                rs.getInt("steps"), rs.getString("stop_reason"), rs.getString("summary"), rs.getString("prompt_version"),
                rs.getString("model"), instant(rs, "started_at"), instant(rs, "finished_at"));
    }

    private AgentAction action(ResultSet rs, int row) throws SQLException {
        Long candidateId = rs.getObject("candidate_id", Long.class);
        return new AgentAction(rs.getLong("id"), rs.getLong("run_id"), rs.getLong("goal_id"),
                AgentAction.Kind.valueOf(rs.getString("kind")), rs.getString("criterion"),
                candidateId, rs.getString("what"), rs.getString("why"),
                AgentAction.Status.valueOf(rs.getString("status")), rs.getString("result"),
                instant(rs, "created_at"), instant(rs, "decided_at"));
    }
}
