package com.hireline.adapter.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.hireline.core.company.CompanyDoc;
import com.hireline.core.port.CompanyDocRepository;

@Repository
class JdbcCompanyDocRepository implements CompanyDocRepository {

    private final JdbcClient jdbc;

    JdbcCompanyDocRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CompanyDoc> current() {
        return jdbc.sql("SELECT DISTINCT ON (kind) * FROM company_doc ORDER BY kind, version DESC")
                .query(this::map).list().stream()
                .sorted(Comparator.comparing(CompanyDoc::kind)).toList();
    }

    @Override
    @Transactional
    public CompanyDoc add(CompanyDoc.Kind kind, String title, String body) {
        // UNIQUE (kind, version) stops two saves at once from both becoming the same version.
        return jdbc.sql("""
                INSERT INTO company_doc (kind, version, title, body)
                VALUES (:kind, (SELECT coalesce(max(version), 0) + 1 FROM company_doc WHERE kind = :kind), :title, :body)
                RETURNING *
                """)
                .param("kind", kind.name()).param("title", title.strip()).param("body", body.strip())
                .query(this::map).single();
    }

    @Override
    public boolean isEmpty() {
        return jdbc.sql("SELECT NOT EXISTS (SELECT 1 FROM company_doc)").query(Boolean.class).single();
    }

    private CompanyDoc map(ResultSet rs, int row) throws SQLException {
        return new CompanyDoc(rs.getLong("id"), CompanyDoc.Kind.valueOf(rs.getString("kind")), rs.getInt("version"),
                rs.getString("title"), rs.getString("body"), rs.getTimestamp("created_at").toInstant());
    }
}
