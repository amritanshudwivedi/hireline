package com.hireline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Boots the whole app against a real Postgres, so the actual migration SQL is exercised. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApplicationStartupTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void healthEndpointReportsUp() {
        String body = http.getForObject("/actuator/health", String.class);

        assertThat(body).contains("\"status\":\"UP\"").contains("\"db\"");
    }

    @Test
    void flywayCreatesAllCoreTables() {
        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                """, String.class);

        assertThat(tables).containsExactlyInAnyOrder(
                "hiring_goal", "role_profile", "candidate", "resume_fact",
                "resume_score", "interview", "stage_event");
    }

    @Test
    void databaseRejectsUnknownStage() {
        Long goalId = jdbc.queryForObject(
                "INSERT INTO hiring_goal (role, target_hires, raw_text) VALUES ('Sales', 20, 'Hire 20') RETURNING id",
                Long.class);

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO candidate (goal_id, name, stage) VALUES (?, 'Test Person', 'MAYBE')", goalId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
