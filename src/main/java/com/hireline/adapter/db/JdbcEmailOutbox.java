package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.email.EmailKind;
import com.hireline.core.email.EmailMessage;
import com.hireline.core.email.EmailStatus;
import com.hireline.core.port.EmailOutbox;

@Repository
class JdbcEmailOutbox implements EmailOutbox {

    private final JdbcClient jdbc;

    JdbcEmailOutbox(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public EmailMessage queue(long candidateId, EmailKind kind, String toAddress, String subject, String body,
                              Duration delay) {
        return jdbc.sql("""
                INSERT INTO email_message (candidate_id, kind, to_address, subject, body, send_after)
                VALUES (:candidateId, :kind, :to, :subject, :body, now() + make_interval(secs => :delaySeconds))
                RETURNING *
                """)
                .param("candidateId", candidateId)
                .param("kind", kind.name())
                .param("to", toAddress)
                .param("subject", subject)
                .param("body", body)
                .param("delaySeconds", delay.toMillis() / 1000.0)
                .query(this::map)
                .single();
    }

    @Override
    public Optional<EmailMessage> lockNextDue() {
        return jdbc.sql("""
                SELECT * FROM email_message
                WHERE status = 'QUEUED' AND send_after <= now()
                ORDER BY send_after, id
                LIMIT 1
                FOR UPDATE SKIP LOCKED
                """)
                .query(this::map)
                .optional();
    }

    @Override
    public void markSent(long id, String deliveredTo) {
        jdbc.sql("""
                UPDATE email_message
                SET status = 'SENT', delivered_to = :deliveredTo, sent_at = now(),
                    attempts = attempts + 1, last_error = NULL
                WHERE id = :id
                """)
                .param("id", id)
                .param("deliveredTo", deliveredTo)
                .update();
    }

    @Override
    public void markAttemptFailed(long id, String error, Duration retryIn) {
        jdbc.sql("""
                UPDATE email_message
                SET attempts = attempts + 1, last_error = :error,
                    status = CASE WHEN CAST(:retrySeconds AS float8) IS NULL THEN 'FAILED' ELSE 'QUEUED' END,
                    send_after = COALESCE(now() + make_interval(secs => CAST(:retrySeconds AS float8)), send_after)
                WHERE id = :id
                """)
                .param("id", id)
                .param("error", error)
                .param("retrySeconds", retryIn == null ? null : retryIn.toMillis() / 1000.0, java.sql.Types.DOUBLE)
                .update();
    }

    @Override
    public boolean cancel(long id) {
        return jdbc.sql("UPDATE email_message SET status = 'CANCELLED' WHERE id = :id AND status = 'QUEUED'")
                .param("id", id)
                .update() == 1;
    }

    @Override
    public int cancelQueued(long candidateId, Collection<EmailKind> kinds) {
        if (kinds.isEmpty()) {
            return 0;
        }
        return jdbc.sql("""
                UPDATE email_message SET status = 'CANCELLED'
                WHERE candidate_id = :candidateId AND status = 'QUEUED' AND kind IN (:kinds)
                """)
                .param("candidateId", candidateId)
                .param("kinds", kinds.stream().map(Enum::name).toList())
                .update();
    }

    @Override
    public boolean requeueFailed(long candidateId, long emailId) {
        return jdbc.sql("""
                UPDATE email_message
                SET status = 'QUEUED', attempts = 0, last_error = NULL, send_after = now()
                WHERE id = :id AND candidate_id = :candidateId AND status = 'FAILED'
                """)
                .param("id", emailId)
                .param("candidateId", candidateId)
                .update() == 1;
    }

    @Override
    public List<EmailMessage> findByCandidate(long candidateId) {
        return jdbc.sql("SELECT * FROM email_message WHERE candidate_id = :candidateId ORDER BY created_at DESC, id DESC")
                .param("candidateId", candidateId)
                .query(this::map)
                .list();
    }

    private EmailMessage map(ResultSet rs, int row) throws SQLException {
        return new EmailMessage(
                rs.getLong("id"),
                rs.getLong("candidate_id"),
                EmailKind.valueOf(rs.getString("kind")),
                rs.getString("to_address"),
                rs.getString("subject"),
                rs.getString("body"),
                EmailStatus.valueOf(rs.getString("status")),
                instant(rs, "send_after"),
                rs.getInt("attempts"),
                rs.getString("last_error"),
                rs.getString("delivered_to"),
                instant(rs, "sent_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
