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

import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.goal.Applications;
import com.hireline.core.goal.HiringGoal;
import com.hireline.core.goal.Intake;
import com.hireline.core.port.GoalRepository;

/** ai_draft_assumptions and recruiter_assumptions are stored as jsonb arrays of strings. */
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
    public HiringGoal create(String rawText, int plannedRounds) {
        return jdbc.sql("INSERT INTO hiring_goal (raw_text, planned_rounds) VALUES (:rawText, :rounds) RETURNING *")
                .param("rawText", rawText)
                .param("rounds", plannedRounds)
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
    public List<HiringGoal> findOpen(LocalDate today) {
        return jdbc.sql("""
                SELECT * FROM hiring_goal g
                WHERE EXISTS (SELECT 1 FROM role_profile p WHERE p.goal_id = g.id AND p.approved_at IS NOT NULL)
                  AND g.applications_open
                  AND (g.applications_close_on IS NULL OR g.applications_close_on >= :today)
                ORDER BY g.created_at DESC, g.id DESC
                """)
                .param("today", today, Types.DATE)
                .query(this::map)
                .list();
    }

    @Override
    public void setApplications(long id, boolean open, LocalDate closeOn, String changedBy) {
        jdbc.sql("""
                UPDATE hiring_goal
                SET applications_open = :open, applications_close_on = :closeOn,
                    applications_changed_by = :changedBy, applications_changed_at = now()
                WHERE id = :id
                """)
                .param("id", id)
                .param("open", open)
                .param("closeOn", closeOn, Types.DATE)
                .param("changedBy", changedBy)
                .update();
    }

    @Override
    public void markDraftDone(long id, String role, int targetHires, LocalDate deadline, List<String> assumptions) {
        jdbc.sql("""
                UPDATE hiring_goal
                SET role = :role, target_hires = :targetHires, deadline = :deadline,
                    ai_draft_assumptions = CAST(:assumptions AS jsonb),
                    ai_draft_status = 'DONE', ai_draft_error = NULL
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
    public boolean settleDraftStatus(long id) {
        return jdbc.sql("""
                UPDATE hiring_goal SET ai_draft_status = 'DONE', ai_draft_error = NULL
                WHERE id = :id AND ai_draft_status IN ('DONE', 'FAILED')
                """)
                .param("id", id)
                .update() == 1;
    }

    @Override
    public void markDraftFailed(long id, String error) {
        jdbc.sql("UPDATE hiring_goal SET ai_draft_status = 'FAILED', ai_draft_error = :error WHERE id = :id")
                .param("id", id)
                .param("error", error)
                .update();
    }

    @Override
    public boolean moveIntake(long id, AiDraftStatus from, AiDraftStatus to, Intake intake) {
        return jdbc.sql("""
                UPDATE hiring_goal SET ai_draft_status = :to, intake = CAST(:intake AS jsonb)
                WHERE id = :id AND ai_draft_status = :from
                """)
                .param("id", id)
                .param("from", from.name())
                .param("to", to.name())
                .param("intake", intakeJson(intake), java.sql.Types.VARCHAR)
                .update() == 1;
    }

    @Override
    public boolean answerIntake(long id, int questions, AiDraftStatus to, Intake intake) {
        return jdbc.sql("""
                UPDATE hiring_goal SET ai_draft_status = :to, intake = CAST(:intake AS jsonb)
                WHERE id = :id AND ai_draft_status = 'QUESTIONS' AND jsonb_array_length(intake -> 'questions') = :questions
                """)
                .param("id", id)
                .param("questions", questions)
                .param("to", to.name())
                .param("intake", intakeJson(intake), java.sql.Types.VARCHAR)
                .update() == 1;
    }

    private String intakeJson(Intake intake) {
        try {
            return intake == null ? null : json.writeValueAsString(intake);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize intake", e);
        }
    }

    @Override
    public boolean restartFailedDraft(long id) {
        return jdbc.sql("""
                UPDATE hiring_goal SET ai_draft_status = 'DRAFTING', ai_draft_error = NULL
                WHERE id = :id AND ai_draft_status = 'FAILED'
                """)
                .param("id", id)
                .update() == 1;
    }

    @Override
    public void startRedraft(long id, List<String> recruiterAssumptions) {
        jdbc.sql("""
                UPDATE hiring_goal
                SET recruiter_assumptions = CAST(:assumptions AS jsonb),
                    ai_draft_status = 'DRAFTING', ai_draft_error = NULL
                WHERE id = :id
                """)
                .param("id", id)
                .param("assumptions", toJson(recruiterAssumptions))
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
        if (value == null) {
            return List.of();
        }
        try {
            return json.readValue(value, STRINGS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad assumptions JSON", e);
        }
    }

    private HiringGoal map(ResultSet rs, int row) throws SQLException {
        return new HiringGoal(
                rs.getLong("id"),
                rs.getString("raw_text"),
                rs.getString("role"),
                rs.getObject("target_hires", Integer.class),
                rs.getObject("deadline", LocalDate.class),
                AiDraftStatus.valueOf(rs.getString("ai_draft_status")),
                rs.getString("ai_draft_error"),
                fromJson(rs.getString("ai_draft_assumptions")),
                fromJson(rs.getString("recruiter_assumptions")),
                new Applications(
                        rs.getBoolean("applications_open"),
                        rs.getObject("applications_close_on", LocalDate.class),
                        rs.getString("applications_changed_by"),
                        rs.getObject("applications_changed_at", OffsetDateTime.class) == null ? null
                                : rs.getObject("applications_changed_at", OffsetDateTime.class).toInstant()),
                rs.getInt("planned_rounds"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                readIntake(rs.getString("intake")));
    }

    private Intake readIntake(String value) {
        try {
            return value == null ? null : json.readValue(value, Intake.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad intake JSON", e);
        }
    }
}
