package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.candidate.RejectionFeedbackDraft;
import com.hireline.core.port.RejectionFeedbackDrafts;

@Repository
class JdbcRejectionFeedbackDrafts implements RejectionFeedbackDrafts {

    private final JdbcClient jdbc;

    JdbcRejectionFeedbackDrafts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> startDrafting(long candidateId) {
        return jdbc.sql("""
                INSERT INTO rejection_feedback_draft (candidate_id, status) VALUES (:id, 'DRAFTING')
                ON CONFLICT (candidate_id) DO UPDATE
                    SET status = 'DRAFTING', error = NULL, created_at = now(), run = gen_random_uuid()
                    WHERE rejection_feedback_draft.status <> 'DRAFTING'
                RETURNING run
                """).param("id", candidateId).query(UUID.class).optional();
    }

    @Override
    public Optional<RejectionFeedbackDraft> find(long candidateId) {
        return jdbc.sql("SELECT * FROM rejection_feedback_draft WHERE candidate_id = :id")
                .param("id", candidateId).query(this::map).optional();
    }

    @Override
    public void saveDraft(long candidateId, UUID run, String draft, String inputHash, String promptVersion, String model) {
        jdbc.sql("""
                UPDATE rejection_feedback_draft SET status = 'DONE', draft = :draft, input_hash = :hash, prompt_version = :pv,
                       model = :model
                WHERE candidate_id = :id AND run = :run AND status = 'DRAFTING'
                """).param("id", candidateId).param("run", run).param("draft", draft).param("hash", inputHash).param("pv", promptVersion)
                .param("model", model).update();
    }

    @Override
    public void markFailed(long candidateId, UUID run, String error) {
        jdbc.sql("""
                UPDATE rejection_feedback_draft SET status = 'FAILED', error = :error
                WHERE candidate_id = :id AND run = :run AND status = 'DRAFTING'
                """).param("id", candidateId).param("run", run).param("error", error, Types.VARCHAR).update();
    }

    @Override
    public int failInterrupted() {
        return jdbc.sql("""
                UPDATE rejection_feedback_draft SET status = 'FAILED', error = 'The app restarted while the AI was drafting.'
                WHERE status = 'DRAFTING'
                """).update();
    }

    @Override
    public void delete(long candidateId) {
        jdbc.sql("DELETE FROM rejection_feedback_draft WHERE candidate_id = :id").param("id", candidateId).update();
    }

    private RejectionFeedbackDraft map(ResultSet rs, int row) throws SQLException {
        return new RejectionFeedbackDraft(rs.getLong("candidate_id"),
                RejectionFeedbackDraft.Status.valueOf(rs.getString("status")), rs.getString("draft"), rs.getString("input_hash"),
                rs.getString("error"),
                rs.getString("prompt_version"), rs.getString("model"), rs.getTimestamp("created_at").toInstant());
    }
}
