package com.hireline.adapter.db;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.port.LlmCache;
import com.hireline.core.port.LlmResponse;

@Repository
class JdbcLlmCache implements LlmCache {

    private final JdbcClient jdbc;

    JdbcLlmCache(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LlmResponse> find(String key) {
        return jdbc.sql("""
                SELECT response_text, model, prompt_version, input_tokens, output_tokens FROM llm_cache WHERE cache_key = :key
                """)
                .param("key", key)
                .query((rs, row) -> new LlmResponse(rs.getString("response_text"), rs.getString("model"),
                        rs.getString("prompt_version"), rs.getLong("input_tokens"), rs.getLong("output_tokens")))
                .optional();
    }

    @Override
    public void save(String key, String promptName, LlmResponse response) {
        jdbc.sql("""
                INSERT INTO llm_cache (cache_key, prompt_name, prompt_version, model, response_text, input_tokens, output_tokens)
                VALUES (:key, :promptName, :promptVersion, :model, :responseText, :inputTokens, :outputTokens)
                ON CONFLICT (cache_key) DO UPDATE
                SET response_text = EXCLUDED.response_text, model = EXCLUDED.model, created_at = now(),
                    input_tokens = EXCLUDED.input_tokens, output_tokens = EXCLUDED.output_tokens
                """)
                .param("inputTokens", response.inputTokens())
                .param("outputTokens", response.outputTokens())
                .param("key", key)
                .param("promptName", promptName)
                .param("promptVersion", response.promptVersion())
                .param("model", response.model())
                .param("responseText", response.rawJson())
                .update();
    }
}
