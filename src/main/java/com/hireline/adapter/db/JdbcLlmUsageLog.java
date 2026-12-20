package com.hireline.adapter.db;

import com.hireline.core.port.LlmUsageLog;
import com.hireline.core.usage.LlmUsage;
import com.hireline.core.usage.UsageLine;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcLlmUsageLog implements LlmUsageLog {

    private final JdbcClient jdbc;

    JdbcLlmUsageLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(LlmUsage usage) {
        jdbc.sql("""
                INSERT INTO llm_usage (prompt_name, feature, model, outcome, candidate_id, input_tokens, output_tokens, cost_usd)
                VALUES (:promptName, :feature, :model, :outcome, :candidateId, :inputTokens, :outputTokens, :cost)
                """)
                .param("promptName", usage.promptName())
                .param("feature", usage.feature().name())
                .param("model", usage.model())
                .param("outcome", usage.outcome().name())
                .param("candidateId", usage.candidateId())
                .param("inputTokens", usage.inputTokens())
                .param("outputTokens", usage.outputTokens())
                .param("cost", usage.cost())
                .update();
    }

    @Override
    public List<UsageLine> summary(Group group, int limit) {
        String key = switch (group) { // fixed column names, never user input
            case ALL -> "'all'";
            case FEATURE -> "feature";
            case MODEL -> "model";
            case CANDIDATE -> "candidate_id::text";
        };
        String where = group == Group.CANDIDATE ? "WHERE candidate_id IS NOT NULL" : "";
        return jdbc.sql("""
                SELECT %s AS key,
                       count(*) FILTER (WHERE outcome <> 'CACHE_HIT') AS calls,
                       count(*) FILTER (WHERE outcome = 'INVALID') AS refused,
                       count(*) FILTER (WHERE outcome = 'CACHE_HIT') AS cache_hits,
                       coalesce(sum(input_tokens) FILTER (WHERE outcome <> 'CACHE_HIT'), 0) AS input_tokens,
                       coalesce(sum(output_tokens) FILTER (WHERE outcome <> 'CACHE_HIT'), 0) AS output_tokens,
                       coalesce(sum(cost_usd) FILTER (WHERE outcome <> 'CACHE_HIT'), 0) AS cost,
                       coalesce(sum(cost_usd) FILTER (WHERE outcome = 'CACHE_HIT'), 0) AS saved,
                       count(*) FILTER (WHERE outcome <> 'CACHE_HIT' AND cost_usd IS NULL) AS unpriced
                FROM llm_usage %s
                GROUP BY 1
                ORDER BY cost DESC, calls DESC, key
                LIMIT :limit
                """.formatted(key, where))
                .param("limit", limit)
                .query((rs, row) -> new UsageLine(rs.getString("key"), rs.getLong("calls"), rs.getLong("refused"),
                        rs.getLong("cache_hits"), rs.getLong("input_tokens"), rs.getLong("output_tokens"),
                        rs.getBigDecimal("cost"), rs.getBigDecimal("saved"), rs.getLong("unpriced")))
                .list();
    }
}
