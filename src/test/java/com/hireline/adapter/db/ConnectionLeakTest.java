package com.hireline.adapter.db;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;

import com.hireline.HireLineIntegrationTest;
import com.zaxxer.hikari.HikariDataSource;

/** The Goals page once leaked a database connection per view (an unclosed JdbcClient stream) until the pool ran out. */
@HireLineIntegrationTest
class ConnectionLeakTest {

    @Autowired DataSource dataSource;
    @Autowired TestRestTemplate http;

    @Test
    void theGoalsPageGivesItsConnectionsBack() throws Exception {
        var pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
        int before = pool.getActiveConnections();
        for (int i = 0; i < 3; i++) {
            assertThat(http.getForEntity("/goals", String.class).getStatusCode().is2xxSuccessful()).isTrue();
        }
        assertThat(pool.getActiveConnections()).isLessThanOrEqualTo(before);
    }
}
