package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hireline.core.interview.InterviewSpec;
import com.hireline.core.port.RoleProfileRepository;
import com.hireline.core.goal.Intake;
import com.hireline.core.profile.Criterion;
import com.hireline.core.profile.JobDescription;
import com.hireline.core.profile.RoleProfile;
import com.hireline.core.profile.Round;
import com.hireline.core.profile.RoundPlan;

/**
 * Criteria, the round plan and the interview spec are stored as jsonb. round_plan is NULL on versions approved
 * before round plans, interview_spec on versions from before step 5c.
 */
@Repository
class JdbcRoleProfileRepository implements RoleProfileRepository {

    private static final TypeReference<List<Criterion>> CRITERIA = new TypeReference<>() {
    };

    private static final TypeReference<List<Round>> ROUNDS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    JdbcRoleProfileRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public RoleProfile insert(long goalId, int version, List<Criterion> criteria, RoundPlan roundPlan,
                              InterviewSpec interviewSpec, String promptVersion, String model) {
        return jdbc.sql("""
                INSERT INTO role_profile (goal_id, version, criteria, round_plan, interview_spec, prompt_version, model)
                VALUES (:goalId, :version, CAST(:criteria AS jsonb), CAST(:roundPlan AS jsonb),
                        CAST(:spec AS jsonb), :promptVersion, :model)
                RETURNING *
                """)
                .param("goalId", goalId)
                .param("version", version)
                .param("criteria", toJson(criteria))
                .param("roundPlan", planJson(roundPlan), Types.VARCHAR)
                .param("spec", specJson(interviewSpec), Types.VARCHAR)
                .param("promptVersion", promptVersion)
                .param("model", model)
                .query(this::map)
                .single();
    }

    @Override
    public Optional<RoleProfile> find(long goalId, int version) {
        return jdbc.sql("SELECT * FROM role_profile WHERE goal_id = :goalId AND version = :version")
                .param("goalId", goalId)
                .param("version", version)
                .query(this::map)
                .optional();
    }

    @Override
    public Optional<RoleProfile> findLatest(long goalId) {
        return jdbc.sql("SELECT * FROM role_profile WHERE goal_id = :goalId ORDER BY version DESC LIMIT 1")
                .param("goalId", goalId)
                .query(this::map)
                .optional();
    }

    @Override
    public Optional<RoleProfile> findLatestApproved(long goalId) {
        return jdbc.sql("""
                SELECT * FROM role_profile WHERE goal_id = :goalId AND approved_at IS NOT NULL
                ORDER BY version DESC LIMIT 1
                """)
                .param("goalId", goalId)
                .query(this::map)
                .optional();
    }

    @Override
    public Map<Long, RoleProfile> findLatestPerGoal() {
        // list(), not stream(): a JdbcClient stream holds its connection until closed, and this one never was, so
        // every Goals page leaked a connection until the pool ran out.
        return jdbc.sql("SELECT DISTINCT ON (goal_id) * FROM role_profile ORDER BY goal_id, version DESC")
                .query(this::map)
                .list().stream()
                .collect(Collectors.toMap(RoleProfile::goalId, Function.identity()));
    }

    @Override
    public void updateDraft(long profileId, List<Criterion> criteria, RoundPlan roundPlan, InterviewSpec interviewSpec) {
        int updated = jdbc.sql("""
                UPDATE role_profile SET criteria = CAST(:criteria AS jsonb), round_plan = CAST(:roundPlan AS jsonb),
                    interview_spec = CAST(:spec AS jsonb)
                WHERE id = :id AND approved_at IS NULL
                """)
                .param("id", profileId)
                .param("criteria", toJson(criteria))
                .param("roundPlan", planJson(roundPlan), Types.VARCHAR)
                .param("spec", specJson(interviewSpec), Types.VARCHAR)
                .update();
        requireOneRow(updated, profileId);
    }

    @Override
    public void replaceDraft(long profileId, List<Criterion> criteria, RoundPlan roundPlan, InterviewSpec interviewSpec,
                             String promptVersion, String model) {
        int updated = jdbc.sql("""
                UPDATE role_profile
                SET criteria = CAST(:criteria AS jsonb), round_plan = CAST(:roundPlan AS jsonb),
                    interview_spec = CAST(:spec AS jsonb), prompt_version = :promptVersion, model = :model
                WHERE id = :id AND approved_at IS NULL
                """)
                .param("id", profileId)
                .param("criteria", toJson(criteria))
                .param("roundPlan", planJson(roundPlan), Types.VARCHAR)
                .param("spec", specJson(interviewSpec), Types.VARCHAR)
                .param("promptVersion", promptVersion)
                .param("model", model)
                .update();
        requireOneRow(updated, profileId);
    }

    @Override
    public boolean deleteDraft(long profileId) {
        return jdbc.sql("""
                DELETE FROM role_profile d
                WHERE d.id = :id AND d.approved_at IS NULL
                  AND EXISTS (SELECT 1 FROM role_profile a WHERE a.goal_id = d.goal_id AND a.approved_at IS NOT NULL)
                """)
                .param("id", profileId)
                .update() == 1;
    }

    @Override
    public boolean approve(long profileId, String approvedBy, List<Criterion> asChecked) {
        return jdbc.sql("""
                UPDATE role_profile SET approved_by = :approvedBy, approved_at = now()
                WHERE id = :id AND approved_at IS NULL AND criteria = CAST(:criteria AS jsonb)
                """)
                .param("id", profileId)
                .param("approvedBy", approvedBy)
                .param("criteria", toJson(asChecked))
                .update() == 1;
    }

    @Override
    public void updateJobDescription(long profileId, JobDescription jobDescription) {
        requireOneRow(jdbc.sql("UPDATE role_profile SET job_description = CAST(:jd AS jsonb) WHERE id = :id AND approved_at IS NULL")
                .param("id", profileId).param("jd", write(jobDescription), Types.VARCHAR).update(), profileId);
    }

    @Override
    public void setIntake(long profileId, Intake intake) {
        requireOneRow(jdbc.sql("UPDATE role_profile SET intake = CAST(:intake AS jsonb) WHERE id = :id AND approved_at IS NULL")
                .param("id", profileId).param("intake", write(intake), Types.VARCHAR).update(), profileId);
    }

    @Override
    public void setContextDocs(long profileId, String versionsJson) {
        requireOneRow(jdbc.sql("UPDATE role_profile SET context_docs = CAST(:docs AS jsonb) WHERE id = :id AND approved_at IS NULL")
                .param("id", profileId).param("docs", versionsJson, Types.VARCHAR).update(), profileId);
    }

    @Override
    public Optional<String> contextDocs(long profileId) {
        return jdbc.sql("SELECT context_docs::text FROM role_profile WHERE id = :id").param("id", profileId)
                .query(String.class).optional();
    }

    private String write(Object value) {
        try {
            return value == null ? null : json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + value.getClass().getSimpleName(), e);
        }
    }

    /** The "approved_at IS NULL" guard makes approved versions immutable even under a race. */
    private static void requireOneRow(int updated, long profileId) {
        if (updated != 1) {
            throw new IllegalStateException("Role profile " + profileId + " is missing or already approved");
        }
    }

    private String toJson(List<Criterion> criteria) {
        try {
            return json.writeValueAsString(criteria);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize criteria", e);
        }
    }

    private String planJson(RoundPlan plan) {
        if (plan == null) {
            return null;
        }
        try {
            return json.writeValueAsString(plan.rounds());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize round plan", e);
        }
    }

    /** Stored without its version: code names it "profile-v<N>" when it loads it. */
    private String specJson(InterviewSpec spec) {
        if (spec == null) {
            return null;
        }
        try {
            return json.writeValueAsString(spec.withVersion(null));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize interview spec", e);
        }
    }

    private RoleProfile map(ResultSet rs, int row) throws SQLException {
        try {
            OffsetDateTime approvedAt = rs.getObject("approved_at", OffsetDateTime.class);
            return new RoleProfile(
                    rs.getLong("id"),
                    rs.getLong("goal_id"),
                    rs.getInt("version"),
                    json.readValue(rs.getString("criteria"), CRITERIA),
                    rs.getString("round_plan") == null ? null
                            : new RoundPlan(json.readValue(rs.getString("round_plan"), ROUNDS)),
                    rs.getString("interview_spec") == null ? null
                            : json.readValue(rs.getString("interview_spec"), InterviewSpec.class),
                    rs.getString("prompt_version"),
                    rs.getString("model"),
                    rs.getString("approved_by"),
                    approvedAt == null ? null : approvedAt.toInstant(),
                    rs.getString("job_description") == null ? null
                            : json.readValue(rs.getString("job_description"), JobDescription.class),
                    rs.getString("intake") == null ? null : json.readValue(rs.getString("intake"), Intake.class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Bad criteria JSON in role_profile " + rs.getLong("id"), e);
        }
    }
}
