package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.candidate.Stage;
import com.hireline.core.manager.ManagerDecision;
import com.hireline.core.manager.ManagerTurn;
import com.hireline.core.port.ManagerRepository;

@Repository
class JdbcManagerRepository implements ManagerRepository {

    private final JdbcClient jdbc;

    JdbcManagerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String token(long goalId) {
        return jdbc.sql("SELECT manager_token FROM hiring_goal WHERE id = :id").param("id", goalId).query(String.class).single();
    }

    @Override
    public Optional<Long> goalForToken(String token) {
        return jdbc.sql("SELECT id FROM hiring_goal WHERE manager_token = :token").param("token", token)
                .query(Long.class).optional();
    }

    @Override
    public Optional<ManagerTurn> startTurn(long goalId, String message) {
        try {
            return Optional.of(jdbc.sql("""
                    INSERT INTO manager_turn (goal_id, message, status) VALUES (:goalId, :message, 'ANSWERING') RETURNING *
                    """).param("goalId", goalId).param("message", message).query(this::turn).single());
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<ManagerTurn> findTurn(long id) {
        return jdbc.sql("SELECT * FROM manager_turn WHERE id = :id").param("id", id).query(this::turn).optional();
    }

    @Override
    public List<ManagerTurn> turns(long goalId) {
        return jdbc.sql("SELECT * FROM manager_turn WHERE goal_id = :id ORDER BY id").param("id", goalId).query(this::turn).list();
    }

    @Override
    public void finishTurn(long id, ManagerTurn.Status status, String answer, String error, String trace,
                           String promptVersion, String model, Collection<Long> candidateIds) {
        jdbc.sql("""
                UPDATE manager_turn SET status = :status, answer = :answer, error = :error, trace = CAST(:trace AS jsonb),
                       prompt_version = :pv, model = :model, answered_at = now(),
                       candidate_ids = CAST(string_to_array(:ids, ',') AS bigint[])
                WHERE id = :id AND status = 'ANSWERING'
                """).param("id", id).param("status", status.name()).param("answer", answer, Types.VARCHAR)
                .param("ids", candidateIds.stream().map(String::valueOf).collect(Collectors.joining(",")))
                .param("error", error, Types.VARCHAR).param("trace", trace, Types.VARCHAR)
                .param("pv", promptVersion, Types.VARCHAR).param("model", model, Types.VARCHAR).update();
    }

    @Override
    public int forget(long candidateId, long goalId, String name) {
        return jdbc.sql("""
                UPDATE manager_turn SET message = '(Removed: a candidate in it deleted their data.)',
                       answer = CASE WHEN answer IS NULL THEN NULL ELSE '(Removed: a candidate in it deleted their data.)' END,
                       trace = NULL, candidate_ids = '{}'
                WHERE :id = ANY(candidate_ids)
                   OR (goal_id = :goalId AND :names <> '' AND (message ~* :names OR coalesce(answer, '') ~* :names))
                """).param("id", candidateId).param("goalId", goalId).param("names", namePattern(name)).update();
    }

    /**
     * The full name or the first name as whole words (managers write "Priya"), case ignored; '' when there is none.
     * Whole words only, so erasing "Ali" leaves "all" and "quality" alone.
     */
    static String namePattern(String name) {
        String full = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (full.isEmpty()) {
            return "";
        }
        String first = full.split(" ")[0];
        java.util.function.Function<String, String> quote = s -> s.replaceAll("([\\\\.^$|?*+()\\[\\]{}])", "\\\\$1");
        return "\\m(" + quote.apply(full) + (first.length() >= 2 && !first.equals(full) ? "|" + quote.apply(first) : "")
                + ")\\M";
    }

    @Override
    public int failInterrupted() {
        return jdbc.sql("""
                UPDATE manager_turn SET status = 'FAILED', error = 'The app restarted while the assistant was answering.',
                       answered_at = now()
                WHERE status = 'ANSWERING'
                """).update();
    }

    @Override
    public Optional<ManagerDecision> propose(long goalId, long candidateId, long turnId, ManagerDecision.Kind decision,
                                             String reason, Stage forStage) {
        try {
            return Optional.of(jdbc.sql("""
                    INSERT INTO manager_decision (goal_id, candidate_id, turn_id, decision, reason, status, for_stage)
                    VALUES (:goalId, :candidateId, :turnId, :decision, :reason, 'PROPOSED', :stage) RETURNING *
                    """).param("goalId", goalId).param("stage", forStage.name()).param("candidateId", candidateId).param("turnId", turnId)
                    .param("decision", decision.name()).param("reason", reason, Types.VARCHAR)
                    .query(this::decision).single());
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<ManagerDecision> findDecision(long id) {
        return jdbc.sql("SELECT * FROM manager_decision WHERE id = :id").param("id", id).query(this::decision).optional();
    }

    @Override
    public List<ManagerDecision> decisions(long goalId) {
        return jdbc.sql("SELECT * FROM manager_decision WHERE goal_id = :id ORDER BY id DESC").param("id", goalId)
                .query(this::decision).list();
    }

    @Override
    public List<ManagerDecision> decisionsFor(long candidateId) {
        // Newest decided first (a later proposal may be confirmed earlier), then the waiting ones.
        return jdbc.sql("SELECT * FROM manager_decision WHERE candidate_id = :id ORDER BY decided_at DESC NULLS LAST, id DESC")
                .param("id", candidateId)
                .query(this::decision).list();
    }

    @Override
    public boolean confirm(long id, String reason) {
        // Checked in the same statement: the candidate is still in the stage and made no move since the proposal.
        return jdbc.sql("""
                UPDATE manager_decision d SET status = 'CONFIRMED', reason = :reason, decided_at = now()
                WHERE d.id = :id AND d.status = 'PROPOSED'
                  AND EXISTS (SELECT 1 FROM candidate c WHERE c.id = d.candidate_id AND c.stage = d.for_stage)
                  AND NOT EXISTS (SELECT 1 FROM stage_event e WHERE e.candidate_id = d.candidate_id AND e.created_at >= d.created_at)
                """).param("id", id).param("reason", reason).update() == 1;
    }

    @Override
    public int markMovedStale(long goalId) {
        return jdbc.sql("""
                UPDATE manager_decision d SET status = 'STALE', decided_at = now()
                FROM candidate c
                WHERE d.goal_id = :goalId AND d.status = 'PROPOSED' AND c.id = d.candidate_id
                  AND (c.stage <> d.for_stage OR EXISTS (SELECT 1 FROM stage_event e
                       WHERE e.candidate_id = d.candidate_id AND e.created_at >= d.created_at))
                """).param("goalId", goalId).update();
    }

    @Override
    public Optional<ManagerDecision> standing(long candidateId) {
        return jdbc.sql("""
                SELECT d.* FROM manager_decision d JOIN candidate c ON c.id = d.candidate_id
                WHERE d.candidate_id = :id AND d.status = 'CONFIRMED' AND d.for_stage = c.stage
                  AND NOT EXISTS (SELECT 1 FROM stage_event e WHERE e.candidate_id = d.candidate_id
                                  AND e.created_at >= d.created_at)
                ORDER BY d.decided_at DESC LIMIT 1
                """).param("id", candidateId).query(this::decision).optional();
    }

    @Override
    public boolean close(long id, ManagerDecision.Status status) {
        return jdbc.sql("UPDATE manager_decision SET status = :status, decided_at = now() WHERE id = :id AND status = 'PROPOSED'")
                .param("id", id).param("status", status.name()).update() == 1;
    }

    private ManagerTurn turn(ResultSet rs, int row) throws SQLException {
        return new ManagerTurn(rs.getLong("id"), rs.getLong("goal_id"), rs.getString("message"),
                ManagerTurn.Status.valueOf(rs.getString("status")), rs.getString("answer"), rs.getString("error"),
                rs.getString("prompt_version"), rs.getString("model"), instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("answered_at")));
    }

    private ManagerDecision decision(ResultSet rs, int row) throws SQLException {
        long turn = rs.getLong("turn_id");
        Long turnId = rs.wasNull() ? null : turn;
        String stage = rs.getString("for_stage");
        return new ManagerDecision(rs.getLong("id"), rs.getLong("goal_id"), rs.getLong("candidate_id"), turnId,
                ManagerDecision.Kind.valueOf(rs.getString("decision")), rs.getString("reason"),
                ManagerDecision.Status.valueOf(rs.getString("status")), stage == null ? null : Stage.valueOf(stage),
                instant(rs.getTimestamp("created_at")), instant(rs.getTimestamp("decided_at")));
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
