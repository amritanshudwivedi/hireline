package com.hireline;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * One real Postgres for all integration tests. Tests that import this share one cached
 * Spring context, so the container starts once per run.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfig {

    /** Replaces SMTP in every integration test. */
    @Bean
    @Primary
    RecordingEmailSender recordingEmailSender() {
        return new RecordingEmailSender();
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>("postgres:16");
    }
}
