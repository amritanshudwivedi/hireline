package com.hireline.adapter.db;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.interviewer.Interviewer;
import com.hireline.core.port.InterviewerRepository;

@Repository
class JdbcInterviewerRepository implements InterviewerRepository {

    private final JdbcClient jdbc;

    JdbcInterviewerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Interviewer> findActive() {
        return jdbc.sql("SELECT * FROM interviewer WHERE active ORDER BY name")
                .query(Interviewer.class)
                .list();
    }

    @Override
    public Optional<Interviewer> find(long id) {
        return jdbc.sql("SELECT * FROM interviewer WHERE id = :id")
                .param("id", id)
                .query(Interviewer.class)
                .optional();
    }

    @Override
    public List<Interviewer> findAll() {
        return jdbc.sql("SELECT * FROM interviewer ORDER BY active DESC, name").query(Interviewer.class).list();
    }

    @Override
    public Optional<Interviewer> findByToken(String token) {
        // An inactive interviewer's link no longer opens anything (they may have left).
        return jdbc.sql("SELECT * FROM interviewer WHERE access_token = :token AND active")
                .param("token", token)
                .query(Interviewer.class)
                .optional();
    }

    @Override
    public List<Long> candidatesInTheirRounds(long interviewerId) {
        // A human round's interviewer is the one picked on the move into it (stage_event.interviewer_id).
        return jdbc.sql("""
                SELECT c.id FROM candidate c
                WHERE c.stage IN ('ROUND_2', 'ROUND_3', 'ROUND_4', 'ROUND_5', 'ROUND_6', 'ROUND_7')
                  AND (SELECT e.interviewer_id FROM stage_event e
                       WHERE e.candidate_id = c.id AND e.to_stage = c.stage
                       ORDER BY e.created_at DESC, e.id DESC LIMIT 1) = :id
                ORDER BY c.id
                """).param("id", interviewerId).query(Long.class).list();
    }
}
