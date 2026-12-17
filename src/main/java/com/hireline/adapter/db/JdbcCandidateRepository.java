package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.Stage;
import com.hireline.core.port.CandidateRepository;

@Repository
class JdbcCandidateRepository implements CandidateRepository {

    private final JdbcClient jdbc;

    JdbcCandidateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Candidate create(long goalId, String name, String email, String resumeFile, String resumeText) {
        return jdbc.sql("""
                INSERT INTO candidate (goal_id, name, email, resume_file, resume_text)
                VALUES (:goalId, :name, :email, :resumeFile, :resumeText)
                RETURNING *
                """)
                .param("goalId", goalId)
                .param("name", name)
                .param("email", email)
                .param("resumeFile", resumeFile)
                .param("resumeText", resumeText)
                .query(this::map)
                .single();
    }

    @Override
    public Optional<Candidate> find(long id) {
        return jdbc.sql("SELECT * FROM candidate WHERE id = :id").param("id", id).query(this::map).optional();
    }

    @Override
    public List<Candidate> findByGoal(long goalId) {
        return jdbc.sql("SELECT * FROM candidate WHERE goal_id = :goalId ORDER BY created_at DESC, id DESC")
                .param("goalId", goalId)
                .query(this::map)
                .list();
    }

    @Override
    public void markFactsDone(long id, String name) {
        jdbc.sql("""
                UPDATE candidate SET name = :name, ai_facts_status = 'DONE', ai_facts_error = NULL
                WHERE id = :id
                """)
                .param("id", id)
                .param("name", name)
                .update();
    }

    @Override
    public void markFactsFailed(long id, String error) {
        jdbc.sql("UPDATE candidate SET ai_facts_status = 'FAILED', ai_facts_error = :error WHERE id = :id")
                .param("id", id)
                .param("error", error)
                .update();
    }

    private Candidate map(ResultSet rs, int row) throws SQLException {
        return new Candidate(
                rs.getLong("id"),
                rs.getLong("goal_id"),
                rs.getString("name"),
                rs.getString("email"),
                rs.getString("resume_file"),
                rs.getString("resume_text"),
                Stage.valueOf(rs.getString("stage")),
                AiFactsStatus.valueOf(rs.getString("ai_facts_status")),
                rs.getString("ai_facts_error"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
