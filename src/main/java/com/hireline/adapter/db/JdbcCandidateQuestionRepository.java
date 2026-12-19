package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.candidate.CandidateQuestion;
import com.hireline.core.port.CandidateQuestionRepository;

@Repository
class JdbcCandidateQuestionRepository implements CandidateQuestionRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcCandidateQuestionRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Optional<CandidateQuestion> add(long candidateId, String question) {
        // The partial unique index (one ANSWERING row per candidate) settles two sends at once: the second fails
        // here, whatever each one's snapshot saw. With one in flight at a time, the count cannot pass the limit.
        try {
            return jdbc.sql("""
                    INSERT INTO candidate_question (candidate_id, question, status)
                    SELECT :candidateId, :question, 'ANSWERING'
                    WHERE (SELECT count(*) FROM candidate_question WHERE candidate_id = :candidateId) < :max
                    RETURNING *
                    """)
                    .param("candidateId", candidateId).param("question", question)
                    .param("max", CandidateQuestion.MAX_QUESTIONS)
                    .query(this::map).optional();
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<CandidateQuestion> find(long id) {
        return jdbc.sql("SELECT * FROM candidate_question WHERE id = :id").param("id", id).query(this::map).optional();
    }

    @Override
    public List<CandidateQuestion> findByCandidate(long candidateId) {
        return jdbc.sql("SELECT * FROM candidate_question WHERE candidate_id = :id ORDER BY created_at, id")
                .param("id", candidateId).query(this::map).list();
    }

    @Override
    public List<CandidateQuestion> findAnswering() {
        return jdbc.sql("SELECT * FROM candidate_question WHERE status = 'ANSWERING' ORDER BY id").query(this::map).list();
    }

    @Override
    public boolean answered(long id, String answer, List<String> sources, String promptVersion, String model) {
        return jdbc.sql("""
                UPDATE candidate_question SET status = 'ANSWERED', answer = :answer, sources = CAST(:sources AS jsonb),
                    prompt_version = :pv, model = :model, answered_at = now()
                WHERE id = :id AND status = 'ANSWERING'
                """)
                .param("id", id).param("answer", answer).param("sources", write(sources), Types.VARCHAR)
                .param("pv", promptVersion).param("model", model).update() == 1;
    }

    @Override
    public boolean forRecruiter(long id, String reason, String promptVersion, String model) {
        return jdbc.sql("""
                UPDATE candidate_question SET status = 'FOR_RECRUITER', reason = :reason,
                    prompt_version = :pv, model = :model, answered_at = now()
                WHERE id = :id AND status = 'ANSWERING'
                """)
                .param("id", id).param("reason", reason).param("pv", promptVersion, Types.VARCHAR)
                .param("model", model, Types.VARCHAR).update() == 1;
    }

    @Override
    public boolean recruiterReplied(long candidateId, long id, String answer) {
        return jdbc.sql("""
                UPDATE candidate_question SET status = 'RECRUITER_REPLIED', answer = :answer, answered_at = now()
                WHERE id = :id AND candidate_id = :candidateId AND status = 'FOR_RECRUITER'
                """)
                .param("id", id).param("candidateId", candidateId).param("answer", answer).update() == 1;
    }

    @Override
    public List<CandidateQuestion> findByStatus(CandidateQuestion.Status status) {
        return jdbc.sql("SELECT * FROM candidate_question WHERE status = :status ORDER BY coalesce(answered_at, created_at) DESC, id DESC LIMIT 200")
                .param("status", status.name()).query(this::map).list();
    }

    @Override
    public java.util.Map<CandidateQuestion.Status, Integer> countByStatus() {
        var counts = new java.util.EnumMap<CandidateQuestion.Status, Integer>(CandidateQuestion.Status.class);
        for (CandidateQuestion.Status s : CandidateQuestion.Status.values()) {
            counts.put(s, 0);
        }
        jdbc.sql("SELECT status, count(*) AS n FROM candidate_question GROUP BY status")
                .query((rs, row) -> counts.put(CandidateQuestion.Status.valueOf(rs.getString("status")), rs.getInt("n")))
                .list();
        return counts;
    }

    private CandidateQuestion map(ResultSet rs, int row) throws SQLException {
        Timestamp answeredAt = rs.getTimestamp("answered_at");
        return new CandidateQuestion(rs.getLong("id"), rs.getLong("candidate_id"), rs.getString("question"),
                CandidateQuestion.Status.valueOf(rs.getString("status")), rs.getString("answer"),
                read(rs.getString("sources")), rs.getString("reason"), rs.getString("prompt_version"),
                rs.getString("model"), rs.getTimestamp("created_at").toInstant(),
                answeredAt == null ? null : answeredAt.toInstant());
    }

    private String write(List<String> sources) {
        try {
            return json.writeValueAsString(sources);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<String> read(String text) {
        if (text == null) {
            return List.of();
        }
        try {
            return json.readValue(text, new TypeReference<List<String>>() { });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad sources on a candidate question", e);
        }
    }
}
