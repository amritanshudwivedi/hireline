package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.interview.Decision;
import com.hireline.core.interview.EndedBy;
import com.hireline.core.interview.Interview;
import com.hireline.core.interview.InterviewStatus;
import com.hireline.core.interview.RoundOneSummary;
import com.hireline.core.interview.ScoringStatus;
import com.hireline.core.interview.SkillScore;
import com.hireline.core.interview.TranscriptTurn;
import com.hireline.core.port.InterviewRepository;

/** transcript, skill_scores, summary and decision_reasons are jsonb. Time checks use the database clock. */
@Repository
class JdbcInterviewRepository implements InterviewRepository {

    private static final TypeReference<List<TranscriptTurn>> TURNS = new TypeReference<>() {
    };
    private static final TypeReference<List<SkillScore>> SCORES = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcInterviewRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Interview create(long candidateId, String token, String rubricVersion, Duration validFor) {
        return jdbc.sql("""
                INSERT INTO interview (candidate_id, token, rubric_version, expires_at)
                VALUES (:candidateId, :token, :rubricVersion, now() + make_interval(secs => :seconds))
                RETURNING *
                """)
                .param("candidateId", candidateId)
                .param("token", token)
                .param("rubricVersion", rubricVersion)
                .param("seconds", (double) validFor.toSeconds())
                .query(this::map)
                .single();
    }

    @Override
    public Optional<Interview> findByToken(String token) {
        return jdbc.sql("SELECT * FROM interview WHERE token = :token").param("token", token).query(this::map).optional();
    }

    @Override
    public Optional<Interview> find(long id) {
        return jdbc.sql("SELECT * FROM interview WHERE id = :id").param("id", id).query(this::map).optional();
    }

    @Override
    public List<Interview> findByCandidate(long candidateId) {
        return jdbc.sql("SELECT * FROM interview WHERE candidate_id = :candidateId ORDER BY created_at DESC, id DESC")
                .param("candidateId", candidateId)
                .query(this::map)
                .list();
    }

    @Override
    public Map<Long, Decision> latestDecisions(long goalId) {
        Map<Long, Decision> decisions = new HashMap<>();
        jdbc.sql("""
                SELECT candidate_id, decision FROM (
                    SELECT DISTINCT ON (i.candidate_id) i.candidate_id, i.decision
                    FROM interview i JOIN candidate c ON c.id = i.candidate_id
                    WHERE c.goal_id = :goalId
                    ORDER BY i.candidate_id, i.created_at DESC, i.id DESC) latest
                WHERE decision IS NOT NULL
                """)
                .param("goalId", goalId)
                .query((rs, n) -> decisions.put(rs.getLong("candidate_id"), Decision.valueOf(rs.getString("decision"))))
                .list();
        return decisions;
    }

    @Override
    public List<ExpiredInvite> expiredUnopened(long goalId) {
        return jdbc.sql("""
                SELECT latest.candidate_id, latest.expires_at FROM (
                    SELECT DISTINCT ON (i.candidate_id) i.candidate_id, i.status, i.started_at, i.expires_at
                    FROM interview i JOIN candidate c ON c.id = i.candidate_id
                    WHERE c.goal_id = :goalId AND c.stage = 'ROUND_1'
                    ORDER BY i.candidate_id, i.created_at DESC, i.id DESC) latest
                WHERE latest.started_at IS NULL
                  AND (latest.status = 'EXPIRED' OR (latest.status = 'PENDING' AND latest.expires_at <= now()))
                ORDER BY latest.expires_at, latest.candidate_id
                """)
                .param("goalId", goalId)
                .query((rs, n) -> new ExpiredInvite(rs.getLong("candidate_id"),
                        rs.getObject("expires_at", java.time.OffsetDateTime.class).toInstant()))
                .list();
    }

    @Override
    public boolean start(long id, TranscriptTurn opening) {
        return jdbc.sql("""
                UPDATE interview
                SET status = 'IN_PROGRESS', started_at = now(), transcript = jsonb_build_array(CAST(:turn AS jsonb))
                WHERE id = :id AND status = 'PENDING' AND expires_at > now()
                """)
                .param("id", id)
                .param("turn", toJson(opening))
                .update() == 1;
    }

    @Override
    public boolean addCandidateMessage(long id, TranscriptTurn message) {
        return jdbc.sql("""
                UPDATE interview
                SET transcript = transcript || jsonb_build_array(CAST(:turn AS jsonb)), awaiting_buyer = true
                WHERE id = :id AND status = 'IN_PROGRESS' AND NOT awaiting_buyer
                """)
                .param("id", id)
                .param("turn", toJson(message))
                .update() == 1;
    }

    @Override
    public void addBuyerReply(long id, TranscriptTurn reply) {
        jdbc.sql("""
                UPDATE interview
                SET transcript = transcript || jsonb_build_array(CAST(:turn AS jsonb)), awaiting_buyer = false
                WHERE id = :id AND status = 'IN_PROGRESS' AND awaiting_buyer -- one reply per candidate message
                """)
                .param("id", id)
                .param("turn", toJson(reply))
                .update();
    }

    @Override
    public boolean isOverTime(long id, Duration limit) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM interview
                               WHERE id = :id AND started_at <= now() - make_interval(secs => :seconds))
                """)
                .param("id", id)
                .param("seconds", (double) limit.toSeconds())
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean complete(long id, EndedBy endedBy) {
        return jdbc.sql("""
                UPDATE interview
                SET status = 'COMPLETED', completed_at = now(), awaiting_buyer = false, scoring_status = 'SCORING',
                    ended_by = :endedBy
                WHERE id = :id AND status = 'IN_PROGRESS'
                """)
                .param("id", id)
                .param("endedBy", endedBy.name())
                .update() == 1;
    }

    @Override
    public void saveScoring(long id, List<SkillScore> scores, RoundOneSummary summary, Decision decision,
                            List<String> reasons, boolean manipulationSuspected, String manipulationNote,
                            String promptVersion, String model) {
        jdbc.sql("""
                UPDATE interview
                SET skill_scores = CAST(:scores AS jsonb), summary = CAST(:summary AS jsonb), decision = :decision,
                    decision_reasons = CAST(:reasons AS jsonb), manipulation_suspected = :suspected,
                    manipulation_note = :note, prompt_version = :promptVersion, model = :model,
                    scoring_status = 'DONE', scoring_error = NULL
                WHERE id = :id
                """)
                .param("id", id)
                .param("scores", toJson(scores))
                .param("summary", toJson(summary))
                .param("decision", decision.name())
                .param("reasons", toJson(reasons))
                .param("suspected", manipulationSuspected)
                .param("note", manipulationNote)
                .param("promptVersion", promptVersion)
                .param("model", model)
                .update();
    }

    @Override
    public void markScoringFailed(long id, String error, String manipulationNote) {
        jdbc.sql("""
                UPDATE interview
                SET scoring_status = 'FAILED', scoring_error = :error,
                    manipulation_suspected = (CAST(:note AS text) IS NOT NULL), manipulation_note = :note
                WHERE id = :id
                """)
                .param("id", id)
                .param("error", error)
                .param("note", manipulationNote)
                .update();
    }

    @Override
    public boolean restartFailedScoring(long id) {
        return jdbc.sql("""
                UPDATE interview SET scoring_status = 'SCORING', scoring_error = NULL
                WHERE id = :id AND scoring_status = 'FAILED'
                """)
                .param("id", id)
                .update() == 1;
    }

    @Override
    public int expireUnused() {
        return jdbc.sql("UPDATE interview SET status = 'EXPIRED' WHERE status = 'PENDING' AND expires_at <= now()").update();
    }

    @Override
    public List<Interview> findOverTime(Duration limit) {
        return jdbc.sql("""
                SELECT * FROM interview
                WHERE status = 'IN_PROGRESS' AND started_at <= now() - make_interval(secs => :seconds)
                """)
                .param("seconds", (double) limit.toSeconds())
                .query(this::map)
                .list();
    }

    @Override
    public void markExpired(long id) {
        jdbc.sql("UPDATE interview SET status = 'EXPIRED', awaiting_buyer = false WHERE id = :id AND status = 'IN_PROGRESS'")
                .param("id", id)
                .update();
    }

    @Override
    public int closeOpen(long candidateId) {
        return jdbc.sql("""
                UPDATE interview SET status = 'EXPIRED', awaiting_buyer = false, closed_by_move = true
                WHERE candidate_id = :candidateId AND status IN ('PENDING', 'IN_PROGRESS')
                """)
                .param("candidateId", candidateId)
                .update();
    }

    @Override
    public Optional<Long> reopenClosed(long candidateId) {
        return jdbc.sql("""
                UPDATE interview
                SET status = CASE WHEN started_at IS NULL THEN 'PENDING' ELSE 'IN_PROGRESS' END,
                    awaiting_buyer = started_at IS NOT NULL AND transcript -> -1 ->> 'speaker' = 'CANDIDATE',
                    closed_by_move = false
                WHERE id = (SELECT max(id) FROM interview WHERE candidate_id = :candidateId)
                  AND status = 'EXPIRED' AND closed_by_move AND scoring_status IS NULL
                  AND (started_at IS NOT NULL OR expires_at > now())
                RETURNING id
                """)
                .param("candidateId", candidateId)
                .query(Long.class)
                .optional();
    }

    @Override
    public List<Interview> findInterrupted() {
        return jdbc.sql("""
                SELECT * FROM interview
                WHERE (status = 'IN_PROGRESS' AND awaiting_buyer) OR scoring_status = 'SCORING'
                """)
                .query(this::map)
                .list();
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize interview data", e);
        }
    }

    private <T> T fromJson(String value, TypeReference<T> type) {
        if (value == null) {
            return null;
        }
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad interview JSON", e);
        }
    }

    private RoundOneSummary summary(String value) {
        if (value == null) {
            return null;
        }
        try {
            return json.readValue(value, RoundOneSummary.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad interview summary JSON", e);
        }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private Interview map(ResultSet rs, int row) throws SQLException {
        String scoring = rs.getString("scoring_status");
        String decision = rs.getString("decision");
        String endedBy = rs.getString("ended_by");
        return new Interview(
                rs.getLong("id"),
                rs.getLong("candidate_id"),
                rs.getString("token"),
                InterviewStatus.valueOf(rs.getString("status")),
                rs.getString("rubric_version"),
                fromJson(rs.getString("transcript"), TURNS),
                rs.getBoolean("awaiting_buyer"),
                instant(rs, "expires_at"),
                instant(rs, "started_at"),
                instant(rs, "completed_at"),
                scoring == null ? null : ScoringStatus.valueOf(scoring),
                rs.getString("scoring_error"),
                fromJson(rs.getString("skill_scores"), SCORES),
                summary(rs.getString("summary")),
                decision == null ? null : Decision.valueOf(decision),
                fromJson(rs.getString("decision_reasons"), STRINGS),
                rs.getBoolean("manipulation_suspected"),
                rs.getString("manipulation_note"),
                rs.getString("prompt_version"),
                rs.getString("model"),
                endedBy == null ? null : EndedBy.valueOf(endedBy));
    }
}
