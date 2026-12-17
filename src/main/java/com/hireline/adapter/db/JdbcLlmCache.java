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
        return jdbc.sql("SELECT response_text, model, prompt_version FROM llm_cache WHERE cache_key = :key")
                .param("key", key)
                .query((rs, row) -> new LlmResponse(
                        rs.getString("response_text"), rs.getString("model"), rs.getString("prompt_version")))
                .optional();
    }

    @Override
    public void save(String key, String promptName, LlmResponse response) {
        jdbc.sql("""
                INSERT INTO llm_cache (cache_key, prompt_name, prompt_version, model, response_text)
                VALUES (:key, :promptName, :promptVersion, :model, :responseText)
                ON CONFLICT (cache_key) DO UPDATE
                SET response_text = EXCLUDED.response_text, model = EXCLUDED.model, created_at = now()
                """)
                .param("key", key)
                .param("promptName", promptName)
                .param("promptVersion", response.promptVersion())
                .param("model", response.model())
                .param("responseText", response.rawJson())
                .update();
    }
}
