package com.hireline.adapter.db;

import java.sql.Types;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.candidate.Actor;
import com.hireline.core.candidate.Stage;
import com.hireline.core.port.StageEventRepository;

@Repository
class JdbcStageEventRepository implements StageEventRepository {

    private final JdbcClient jdbc;

    JdbcStageEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(long candidateId, Stage from, Stage to, Actor actor, String reason) {
        jdbc.sql("""
                INSERT INTO stage_event (candidate_id, from_stage, to_stage, actor, reason)
                VALUES (:candidateId, :from, :to, :actor, :reason)
                """)
                .param("candidateId", candidateId)
                .param("from", from == null ? null : from.name(), Types.VARCHAR)
                .param("to", to.name())
                .param("actor", actor.name())
                .param("reason", reason)
                .update();
    }
}
