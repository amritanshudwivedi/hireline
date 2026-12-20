package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.hireline.core.candidate.AiFactsStatus;
import com.hireline.core.candidate.Candidate;
import com.hireline.core.candidate.CandidateSource;
import com.hireline.core.candidate.Stage;
import com.hireline.core.profile.PlanInUse;
import com.hireline.core.port.CandidateRepository;
import com.hireline.core.scoring.RankedCandidate;

@Repository
class JdbcCandidateRepository implements CandidateRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcCandidateRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Candidate create(long goalId, String name, String email, String resumeFile, String resumeText,
                            CandidateSource source) {
        return jdbc.sql("""
                INSERT INTO candidate (goal_id, name, email, resume_file, resume_text, source)
                VALUES (:goalId, :name, :email, :resumeFile, :resumeText, :source)
                RETURNING *
                """)
                .param("source", source.name())
                .param("goalId", goalId)
                .param("name", name)
                .param("email", email)
                .param("resumeFile", resumeFile)
                .param("resumeText", resumeText)
                .query(this::map)
                .single();
    }

    @Override
    public Optional<Candidate> find(long id) {
        return jdbc.sql("SELECT * FROM candidate WHERE id = :id").param("id", id).query(this::map).optional();
    }

    @Override
    public List<Candidate> findByGoal(long goalId) {
        return jdbc.sql("SELECT * FROM candidate WHERE goal_id = :goalId ORDER BY created_at DESC, id DESC")
                .param("goalId", goalId)
                .query(this::map)
                .list();
    }

    /**
     * The ranking rule lives in this ORDER BY, so paging is done by the database:
     * must-haves met first, then score; not yet scored last; ties by upload order.
     */
    @Override
    public List<RankedCandidate> findRanked(long goalId, int profileVersion, int limit, int offset) {
        return jdbc.sql("""
                SELECT c.*, s.score, s.must_haves_met, s.breakdown
                FROM candidate c
                LEFT JOIN resume_score s ON s.candidate_id = c.id AND s.profile_version = :version
                WHERE c.goal_id = :goalId
                ORDER BY s.must_haves_met DESC NULLS LAST, s.score DESC NULLS LAST, c.id
                LIMIT :limit OFFSET :offset
                """)
                .param("goalId", goalId)
                .param("version", profileVersion)
                .param("limit", limit)
                .param("offset", offset)
                .query((rs, row) -> new RankedCandidate(map(rs, row),
                        rs.getString("breakdown") == null ? null : ScoreJson.read(json, rs)))
                .list();
    }

    @Override
    public Optional<Candidate> findByAccessToken(String token) {
        return jdbc.sql("SELECT * FROM candidate WHERE access_token = :token")
                .param("token", token)
                .query(this::map)
                .optional();
    }

    @Override
    public boolean existsByEmail(long goalId, String email) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM candidate WHERE goal_id = :goalId AND lower(email) = lower(:email))")
                .param("goalId", goalId)
                .param("email", email)
                .query(Boolean.class)
                .single();
    }

    @Override
    public void delete(long id) {
        jdbc.sql("DELETE FROM candidate WHERE id = :id").param("id", id).update();
    }

    @Override
    public Map<Long, Integer> countHiredPerGoal() {
        Map<Long, Integer> hired = new HashMap<>();
        jdbc.sql("SELECT goal_id, count(*) AS n FROM candidate WHERE stage = 'HIRED' GROUP BY goal_id")
                .query((rs, i) -> hired.put(rs.getLong("goal_id"), rs.getInt("n")))
                .list();
        return hired;
    }

    @Override
    public int countByGoal(long goalId) {
        return jdbc.sql("SELECT count(*) FROM candidate WHERE goal_id = :goalId")
                .param("goalId", goalId)
                .query(Integer.class)
                .single();
    }

    @Override
    public List<Long> findNeedingScreening() {
        return jdbc.sql("""
                SELECT c.id
                FROM candidate c
                JOIN LATERAL (
                    SELECT version FROM role_profile p
                    WHERE p.goal_id = c.goal_id AND p.approved_at IS NOT NULL
                    ORDER BY version DESC LIMIT 1
                ) approved ON true
                WHERE c.ai_facts_status = 'EXTRACTING'
                   OR (c.ai_facts_status = 'DONE' AND NOT EXISTS (
                        SELECT 1 FROM resume_score s
                        WHERE s.candidate_id = c.id AND s.profile_version = approved.version))
                ORDER BY c.id
                """)
                .query(Long.class)
                .list();
    }

    @Override
    public boolean restartFailedScreening(long id) {
        return jdbc.sql("""
                UPDATE candidate SET ai_facts_status = 'EXTRACTING', ai_facts_error = NULL
                WHERE id = :id AND ai_facts_status = 'FAILED'
                """)
                .param("id", id)
                .update() == 1;
    }

    @Override
    public void markFactsExtracting(long id) {
        jdbc.sql("UPDATE candidate SET ai_facts_status = 'EXTRACTING', ai_facts_error = NULL WHERE id = :id")
                .param("id", id)
                .update();
    }

    @Override
    public void markFactsDone(long id, String name) {
        jdbc.sql("""
                UPDATE candidate SET name = :name, ai_facts_status = 'DONE', ai_facts_error = NULL
                WHERE id = :id
                """)
                .param("id", id)
                .param("name", name)
                .update();
    }

    @Override
    public void markFactsFailed(long id, String error) {
        jdbc.sql("UPDATE candidate SET ai_facts_status = 'FAILED', ai_facts_error = :error WHERE id = :id")
                .param("id", id)
                .param("error", error)
                .update();
    }

    private Candidate map(ResultSet rs, int row) throws SQLException {
        return new Candidate(
                rs.getLong("id"),
                rs.getLong("goal_id"),
                rs.getString("name"),
                rs.getString("email"),
                rs.getString("resume_file"),
                rs.getString("resume_text"),
                Stage.valueOf(rs.getString("stage")),
                AiFactsStatus.valueOf(rs.getString("ai_facts_status")),
                rs.getString("ai_facts_error"),
                CandidateSource.valueOf(rs.getString("source")),
                rs.getString("access_token"),
                rs.getObject("round_plan_version", Integer.class),
                rs.getString("round_plan_source") == null ? null : PlanInUse.Source.valueOf(rs.getString("round_plan_source")),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    @Override
    public boolean moveStage(long id, Stage from, Stage to) {
        return jdbc.sql("UPDATE candidate SET stage = :to WHERE id = :id AND stage = :from")
                .param("id", id)
                .param("from", from.name())
                .param("to", to.name())
                .update() == 1;
    }

    @Override
    public boolean enterRoundOne(long id, int planVersion, PlanInUse.Source planSource) {
        return jdbc.sql("""
                UPDATE candidate SET stage = 'ROUND_1', round_plan_version = :version, round_plan_source = :source
                WHERE id = :id AND stage = 'SCREENED'
                """)
                .param("id", id)
                .param("version", planVersion)
                .param("source", planSource.name())
                .update() == 1;
    }
}
