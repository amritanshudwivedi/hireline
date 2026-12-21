package com.hireline.adapter.db;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.llm.ProviderChoice;
import com.hireline.core.llm.ProviderChoice.Slot;
import com.hireline.core.port.ProviderChoiceStore;

@Repository
class JdbcProviderChoiceStore implements ProviderChoiceStore {

    private final JdbcClient jdbc;

    JdbcProviderChoiceStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ProviderChoice> find() {
        return jdbc.sql("SELECT main_provider, fallback_provider FROM ai_provider_setting WHERE id = 1")
                .query((rs, row) -> new ProviderChoice(Slot.valueOf(rs.getString("main_provider")),
                        rs.getString("fallback_provider") == null ? null : Slot.valueOf(rs.getString("fallback_provider"))))
                .optional();
    }

    @Override
    public void save(ProviderChoice choice) {
        jdbc.sql("""
                INSERT INTO ai_provider_setting (id, main_provider, fallback_provider, changed_at)
                VALUES (1, :main, :fallback, now())
                ON CONFLICT (id) DO UPDATE SET main_provider = EXCLUDED.main_provider,
                    fallback_provider = EXCLUDED.fallback_provider, changed_at = now()
                """)
                .param("main", choice.main().name())
                .param("fallback", choice.fallback() == null ? null : choice.fallback().name())
                .update();
    }
}
