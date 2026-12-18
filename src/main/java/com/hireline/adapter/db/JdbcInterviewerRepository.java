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
        return jdbc.sql("SELECT id, name, role, skills, active FROM interviewer WHERE active ORDER BY name")
                .query(Interviewer.class)
                .list();
    }

    @Override
    public Optional<Interviewer> find(long id) {
        return jdbc.sql("SELECT id, name, role, skills, active FROM interviewer WHERE id = :id")
                .param("id", id)
                .query(Interviewer.class)
                .optional();
    }
}
