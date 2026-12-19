package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.Stage;
import com.hireline.core.port.RoundFeedbackRepository;

@Repository
class JdbcRoundFeedbackRepository implements RoundFeedbackRepository {

    private final JdbcClient jdbc;

    JdbcRoundFeedbackRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public RoundFeedback add(long candidateId, Stage forStage, Long interviewerId, String feedback) {
        return jdbc.sql("""
                INSERT INTO round_feedback (candidate_id, for_stage, interviewer_id, feedback)
                VALUES (:candidateId, :forStage, :interviewerId, :feedback)
                RETURNING *
                """)
                .param("candidateId", candidateId)
                .param("forStage", forStage.name())
                .param("interviewerId", interviewerId)
                .param("feedback", feedback)
                .query(this::map)
                .single();
    }

    @Override
    public List<RoundFeedback> findByCandidate(long candidateId) {
        return jdbc.sql("SELECT * FROM round_feedback WHERE candidate_id = :id ORDER BY created_at DESC, id DESC")
                .param("id", candidateId).query(this::map).list();
    }

    @Override
    public Set<Long> feedbackInCurrentRound(long goalId) {
        return new HashSet<>(jdbc.sql("""
                SELECT c.id FROM candidate c
                WHERE c.goal_id = :goalId AND EXISTS (
                    SELECT 1 FROM round_feedback f
                    WHERE f.candidate_id = c.id AND f.for_stage = c.stage
                      AND f.created_at > (SELECT max(e.created_at) FROM stage_event e
                                          WHERE e.candidate_id = c.id AND e.to_stage = c.stage))
                """).param("goalId", goalId).query(Long.class).list());
    }

    private RoundFeedback map(ResultSet rs, int row) throws SQLException {
        return new RoundFeedback(rs.getLong("id"), rs.getLong("candidate_id"), Stage.valueOf(rs.getString("for_stage")),
                rs.getObject("interviewer_id", Long.class), rs.getString("feedback"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
