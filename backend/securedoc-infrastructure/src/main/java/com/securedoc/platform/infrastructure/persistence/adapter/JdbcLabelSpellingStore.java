package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.LabelSpellingStore;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Tables label_spelling_documents and label_spelling_counts (migration 104, task 0168 part 3a). Spellings, kinds and
 * counts only, never a value. The document row makes each document count once; the count stays when a document is
 * erased.
 */
@Repository
public class JdbcLabelSpellingStore implements LabelSpellingStore {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcLabelSpellingStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    // Its own transaction: counting never takes the reviewer's decision down with it.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean countRedact(TenantId tenant, EntityType kind, String spelling, DocumentId document, Instant at) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("tenant", UUID.fromString(tenant.toString()))
                .addValue("kind", kind.name())
                .addValue("spelling", spelling)
                .addValue("document", UUID.fromString(document.toString()))
                .addValue("at", Timestamp.from(at));
        int added = jdbc.update("""
                insert into label_spelling_documents (tenant_id, entity_type, spelling, document_id, counted_at)
                values (:tenant, :kind, :spelling, :document, :at)
                on conflict do nothing""", p);
        if (added == 0) return false;
        jdbc.update("""
                insert into label_spelling_counts (tenant_id, entity_type, spelling, documents, last_seen_at)
                values (:tenant, :kind, :spelling, 1, :at)
                on conflict (tenant_id, entity_type, spelling)
                do update set documents = label_spelling_counts.documents + 1,
                              last_seen_at = greatest(label_spelling_counts.last_seen_at, excluded.last_seen_at)""", p);
        return true;
    }

    @Override
    public List<Count> counts(TenantId tenant) {
        return jdbc.query("""
                        select entity_type, spelling, documents, last_seen_at from label_spelling_counts
                        where tenant_id = :tenant order by documents desc, spelling""",
                new MapSqlParameterSource("tenant", UUID.fromString(tenant.toString())),
                (rs, n) -> new Count(EntityType.valueOf(rs.getString("entity_type")), rs.getString("spelling"),
                        rs.getInt("documents"), rs.getTimestamp("last_seen_at").toInstant()));
    }
}
