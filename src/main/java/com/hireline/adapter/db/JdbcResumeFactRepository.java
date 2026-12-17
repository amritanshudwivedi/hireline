package com.hireline.adapter.db;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.hireline.core.port.ResumeFactRepository;
import com.hireline.core.resume.Match;
import com.hireline.core.resume.ResumeFact;

@Repository
class JdbcResumeFactRepository implements ResumeFactRepository {

    private final JdbcClient jdbc;

    JdbcResumeFactRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * ON CONFLICT DO NOTHING: if two jobs read the same new criterion at once, the first answer stays.
     * Callers run this inside a transaction together with the score and candidate status.
     */
    @Override
    public void addMissing(long candidateId, List<ResumeFact> facts) {
        for (ResumeFact fact : facts) {
            jdbc.sql("""
                    INSERT INTO resume_fact (candidate_id, criterion, match, value, evidence_quote,
                                             quote_verified, prompt_version, model)
                    VALUES (:candidateId, :criterion, :match, :value, :quote, :verified, :promptVersion, :model)
                    ON CONFLICT (candidate_id, criterion) DO NOTHING
                    """)
                    .param("candidateId", candidateId)
                    .param("criterion", fact.criterion())
                    .param("match", fact.match().name())
                    .param("value", fact.value())
                    .param("quote", fact.evidenceQuote())
                    .param("verified", fact.quoteVerified())
                    .param("promptVersion", fact.promptVersion())
                    .param("model", fact.model())
                    .update();
        }
    }

    @Override
    public List<ResumeFact> findByCandidate(long candidateId) {
        return jdbc.sql("SELECT * FROM resume_fact WHERE candidate_id = :candidateId ORDER BY id")
                .param("candidateId", candidateId)
                .query((rs, row) -> new ResumeFact(
                        rs.getString("criterion"),
                        Match.valueOf(rs.getString("match")),
                        rs.getString("value"),
                        rs.getString("evidence_quote"),
                        rs.getBoolean("quote_verified"),
                        rs.getString("prompt_version"),
                        rs.getString("model")))
                .list();
    }
}
