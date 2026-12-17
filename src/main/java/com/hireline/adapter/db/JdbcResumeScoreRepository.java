package com.hireline.adapter.db;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.port.ResumeScoreRepository;
import com.hireline.core.scoring.ResumeScore;

@Repository
class JdbcResumeScoreRepository implements ResumeScoreRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcResumeScoreRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void save(long candidateId, int profileVersion, ResumeScore score) {
        jdbc.sql("""
                INSERT INTO resume_score (candidate_id, profile_version, score, must_haves_met, breakdown)
                VALUES (:candidateId, :version, :score, :mustHavesMet, CAST(:breakdown AS jsonb))
                ON CONFLICT (candidate_id, profile_version) DO UPDATE
                SET score = EXCLUDED.score, must_haves_met = EXCLUDED.must_haves_met,
                    breakdown = EXCLUDED.breakdown, created_at = now()
                """)
                .param("candidateId", candidateId)
                .param("version", profileVersion)
                .param("score", score.score())
                .param("mustHavesMet", score.mustHavesMet())
                .param("breakdown", ScoreJson.breakdown(json, score))
                .update();
    }

    @Override
    public Optional<ResumeScore> find(long candidateId, int profileVersion) {
        return jdbc.sql("""
                SELECT score, must_haves_met, breakdown FROM resume_score
                WHERE candidate_id = :candidateId AND profile_version = :version
                """)
                .param("candidateId", candidateId)
                .param("version", profileVersion)
                .query((rs, row) -> ScoreJson.read(json, rs))
                .optional();
    }
}
