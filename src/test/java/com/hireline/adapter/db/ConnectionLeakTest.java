package com.hireline.adapter.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;

import com.hireline.HireLineIntegrationTest;
import com.hireline.app.goal.CreateGoal;
import com.hireline.core.goal.AiDraftStatus;
import com.hireline.core.port.GoalRepository;
import com.zaxxer.hikari.HikariDataSource;

/**
 * The Goals page once leaked a database connection per view (an unclosed JdbcClient stream) until the pool ran out.
 * Viewing it more times than the pool has connections would then hang and fail. Counting busy connections instead
 * would be flaky, since background jobs share the pool.
 */
@HireLineIntegrationTest
class ConnectionLeakTest {

    @Autowired DataSource dataSource;
    @Autowired TestRestTemplate http;
    @Autowired CreateGoal createGoal;
    @Autowired GoalRepository goals;

    @Test
    void theGoalsPageCanBeViewedMoreTimesThanThePoolHasConnections() throws Exception {
        // A goal with a drafted profile, so the page reads role profiles.
        long goal = createGoal.create("Hire 3 SDRs, connection leak test " + System.nanoTime()).id();
        await().atMost(Duration.ofSeconds(10)).until(() -> goals.find(goal).orElseThrow().aiDraftStatus() == AiDraftStatus.DONE);

        int views = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize() + 2;
        for (int i = 0; i < views; i++) {
            assertThat(http.getForEntity("/goals", String.class).getStatusCode().is2xxSuccessful()).as("view %d", i + 1).isTrue();
        }
    }
}
