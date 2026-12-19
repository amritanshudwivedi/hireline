package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.candidate.HireVerdict;
import com.hireline.core.candidate.RoundFeedback;
import com.hireline.core.candidate.RoundSummary;
import com.hireline.core.candidate.Stage;
import com.hireline.core.port.RoundFeedbackRepository;

@Repository
class JdbcRoundFeedbackRepository implements RoundFeedbackRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcRoundFeedbackRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public RoundFeedback addFromInterviewer(long candidateId, Stage forStage, long interviewerId, HireVerdict verdict,
                                            String notes, String transcript) {
        return jdbc.sql("""
                INSERT INTO round_feedback (candidate_id, for_stage, interviewer_id, feedback, source, verdict, transcript,
                                            summary_status)
                VALUES (:candidateId, :forStage, :interviewerId, :notes, 'INTERVIEWER', :verdict, :transcript,
                        CASE WHEN CAST(:transcript AS text) IS NULL THEN NULL ELSE 'SUMMARIZING' END)
                RETURNING *
                """)
                .param("candidateId", candidateId)
                .param("forStage", forStage.name())
                .param("interviewerId", interviewerId)
                .param("notes", notes, java.sql.Types.VARCHAR)
                .param("verdict", verdict.name())
                .param("transcript", transcript, java.sql.Types.VARCHAR)
                .query(this::map)
                .single();
    }

    @Override
    public Optional<RoundFeedback> find(long id) {
        return jdbc.sql("SELECT * FROM round_feedback WHERE id = :id").param("id", id).query(this::map).optional();
    }

    @Override
    public boolean saveSummary(long id, RoundSummary summary, String promptVersion, String model) {
        String text;
        try {
            text = json.writeValueAsString(summary);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the summary", e);
        }
        return jdbc.sql("""
                UPDATE round_feedback SET summary_status = 'DONE', summary = CAST(:summary AS jsonb), summary_error = NULL,
                       prompt_version = :promptVersion, model = :model
                WHERE id = :id AND summary_status = 'SUMMARIZING'
                """)
                .param("id", id).param("summary", text).param("promptVersion", promptVersion).param("model", model)
                .update() == 1;
    }

    @Override
    public boolean markSummaryFailed(long id, String error) {
        return jdbc.sql("""
                UPDATE round_feedback SET summary_status = 'FAILED', summary_error = :error
                WHERE id = :id AND summary_status = 'SUMMARIZING'
                """).param("id", id).param("error", error, java.sql.Types.VARCHAR).update() == 1;
    }

    @Override
    public List<Long> findSummarizing() {
        return jdbc.sql("SELECT id FROM round_feedback WHERE summary_status = 'SUMMARIZING' ORDER BY id")
                .query(Long.class).list();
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
        String verdict = rs.getString("verdict");
        String status = rs.getString("summary_status");
        String summary = rs.getString("summary");
        RoundSummary read;
        try {
            read = summary == null ? null : json.readValue(summary, RoundSummary.class);
        } catch (JsonProcessingException e) {
            throw new SQLException("Unreadable round summary " + rs.getLong("id"), e);
        }
        return new RoundFeedback(rs.getLong("id"), rs.getLong("candidate_id"), Stage.valueOf(rs.getString("for_stage")),
                rs.getObject("interviewer_id", Long.class), rs.getString("feedback"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                RoundFeedback.Source.valueOf(rs.getString("source")), verdict == null ? null : HireVerdict.valueOf(verdict),
                rs.getString("transcript"), status == null ? null : RoundFeedback.SummaryStatus.valueOf(status), read,
                rs.getString("prompt_version"), rs.getString("model"));
    }
}
