package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;
import com.hireline.core.candidate.StageEvent;
import com.hireline.core.interview.Decision;
import com.hireline.core.port.StageEventRepository;

@Repository
class JdbcStageEventRepository implements StageEventRepository {

    private final JdbcClient jdbc;

    JdbcStageEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(StageEvent e) {
        jdbc.sql("""
                INSERT INTO stage_event (candidate_id, from_stage, to_stage, actor, reason, recommendation,
                                         overrides_recommendation, interviewer_id, source)
                VALUES (:candidateId, :from, :to, :actor, :reason, :recommendation, :override, :interviewerId, :source)
                """)
                .param("candidateId", e.candidateId())
                .param("from", e.from() == null ? null : e.from().name(), Types.VARCHAR)
                .param("to", e.to().name())
                .param("actor", e.actor().name())
                .param("reason", e.reason(), Types.VARCHAR)
                .param("recommendation", e.recommendation() == null ? null : e.recommendation().name(), Types.VARCHAR)
                .param("override", e.overridesRecommendation())
                .param("interviewerId", e.interviewerId(), Types.BIGINT)
                .param("source", e.source() == null ? null : e.source().name(), Types.VARCHAR)
                .update();
    }

    @Override
    public List<StageEvent.Logged> findByCandidate(long candidateId) {
        return jdbc.sql("""
                SELECT e.*, i.name AS interviewer_name, i.role AS interviewer_role
                FROM stage_event e LEFT JOIN interviewer i ON i.id = e.interviewer_id
                WHERE e.candidate_id = :candidateId
                ORDER BY e.created_at, e.id
                """)
                .param("candidateId", candidateId)
                .query(this::map)
                .list();
    }

    @Override
    public Optional<Stage> rejectedFrom(long candidateId) {
        return jdbc.sql("""
                SELECT from_stage FROM stage_event
                WHERE candidate_id = :candidateId AND to_stage = 'REJECTED' AND from_stage IS NOT NULL
                ORDER BY created_at DESC, id DESC LIMIT 1
                """)
                .param("candidateId", candidateId)
                .query(String.class)
                .optional()
                .map(Stage::valueOf);
    }

    private StageEvent.Logged map(ResultSet rs, int row) throws SQLException {
        String from = rs.getString("from_stage");
        String recommendation = rs.getString("recommendation");
        String source = rs.getString("source");
        StageEvent event = new StageEvent(
                rs.getLong("candidate_id"),
                from == null ? null : Stage.valueOf(from),
                Stage.valueOf(rs.getString("to_stage")),
                Actor.valueOf(rs.getString("actor")),
                rs.getString("reason"),
                recommendation == null ? null : Decision.valueOf(recommendation),
                rs.getBoolean("overrides_recommendation"),
                rs.getObject("interviewer_id", Long.class),
                source == null ? null : StageEvent.Source.valueOf(source));
        return new StageEvent.Logged(event, rs.getString("interviewer_name"), rs.getString("interviewer_role"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
