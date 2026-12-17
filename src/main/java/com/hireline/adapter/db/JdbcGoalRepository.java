package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.hireline.core.goal.DraftStatus;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.port.GoalRepository;

/** draft_assumptions is stored as a jsonb array of strings. */
@Repository
class JdbcGoalRepository implements GoalRepository {

    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcGoalRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public HiringGoal create(String rawText) {
        return jdbc.sql("INSERT INTO hiring_goal (raw_text) VALUES (:rawText) RETURNING *")
                .param("rawText", rawText)
                .query(this::map)
                .single();
    }

    @Override
    public Optional<HiringGoal> find(long id) {
        return jdbc.sql("SELECT * FROM hiring_goal WHERE id = :id")
                .param("id", id)
                .query(this::map)
                .optional();
    }

    @Override
    public List<HiringGoal> findAll() {
        return jdbc.sql("SELECT * FROM hiring_goal ORDER BY created_at DESC, id DESC")
                .query(this::map)
                .list();
    }

    @Override
    public void markReady(long id, String role, int targetHires, LocalDate deadline, List<String> assumptions) {
        jdbc.sql("""
                UPDATE hiring_goal
                SET role = :role, target_hires = :targetHires, deadline = :deadline,
                    draft_assumptions = CAST(:assumptions AS jsonb),
                    draft_status = 'READY', draft_error = NULL
                WHERE id = :id
                """)
                .param("id", id)
                .param("role", role)
                .param("targetHires", targetHires)
                .param("deadline", deadline, Types.DATE)
                .param("assumptions", toJson(assumptions))
                .update();
    }

    @Override
    public void markFailed(long id, String error) {
        jdbc.sql("UPDATE hiring_goal SET draft_status = 'FAILED', draft_error = :error WHERE id = :id")
                .param("id", id)
                .param("error", error)
                .update();
    }

    @Override
    public void updateDetails(long id, String role, int targetHires, LocalDate deadline) {
        jdbc.sql("UPDATE hiring_goal SET role = :role, target_hires = :targetHires, deadline = :deadline WHERE id = :id")
                .param("id", id)
                .param("role", role)
                .param("targetHires", targetHires)
                .param("deadline", deadline, Types.DATE)
                .update();
    }

    private String toJson(List<String> values) {
        try {
            return json.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize assumptions", e);
        }
    }

    private List<String> fromJson(String value) {
        try {
            return json.readValue(value, STRINGS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad draft_assumptions JSON", e);
        }
    }

    private HiringGoal map(ResultSet rs, int row) throws SQLException {
        return new HiringGoal(
                rs.getLong("id"),
                rs.getString("raw_text"),
                rs.getString("role"),
                rs.getObject("target_hires", Integer.class),
                rs.getObject("deadline", LocalDate.class),
                DraftStatus.valueOf(rs.getString("draft_status")),
                rs.getString("draft_error"),
                fromJson(rs.getString("draft_assumptions")),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
