package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    public Map<Long, Set<Stage>> roundsWithFeedback(long goalId) {
        Map<Long, Set<Stage>> rounds = new HashMap<>();
        jdbc.sql("""
                SELECT DISTINCT f.candidate_id, f.for_stage FROM round_feedback f
                JOIN candidate c ON c.id = f.candidate_id WHERE c.goal_id = :goalId
                """)
                .param("goalId", goalId)
                .query((rs, n) -> rounds.computeIfAbsent(rs.getLong("candidate_id"), id -> EnumSet.noneOf(Stage.class))
                        .add(Stage.valueOf(rs.getString("for_stage"))))
                .list();
        return rounds;
    }

    private RoundFeedback map(ResultSet rs, int row) throws SQLException {
        return new RoundFeedback(rs.getLong("id"), rs.getLong("candidate_id"), Stage.valueOf(rs.getString("for_stage")),
                rs.getObject("interviewer_id", Long.class), rs.getString("feedback"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
