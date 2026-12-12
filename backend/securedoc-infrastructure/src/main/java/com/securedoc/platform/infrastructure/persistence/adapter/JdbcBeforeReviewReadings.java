package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.BeforeReviewReadings;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Task 0316 (migration 116): {@code before_review_page_readings}. Page numbers and image fingerprints only. */
@Repository
public class JdbcBeforeReviewReadings implements BeforeReviewReadings {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcBeforeReviewReadings(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    // Its own transaction: a failure here never takes the check's work down with it (the page is then read again).
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void replace(TenantId tenant, DocumentId document, Map<Integer, String> cleanPages, Instant at) {
        MapSqlParameterSource key = key(tenant, document);
        jdbc.update("delete from before_review_page_readings where document_id = :document and tenant_id = :tenant", key);
        for (Map.Entry<Integer, String> page : cleanPages.entrySet()) {
            jdbc.update("""
                    insert into before_review_page_readings (document_id, tenant_id, page_number, image_fingerprint, read_at)
                    values (:document, :tenant, :page, :fingerprint, :at)""",
                    key(tenant, document).addValue("page", page.getKey()).addValue("fingerprint", page.getValue())
                            .addValue("at", Timestamp.from(at)));
        }
    }

    @Override
    public Map<Integer, String> cleanPages(TenantId tenant, DocumentId document) {
        Map<Integer, String> pages = new TreeMap<>();
        jdbc.query("select page_number, image_fingerprint from before_review_page_readings"
                        + " where document_id = :document and tenant_id = :tenant", key(tenant, document),
                rs -> {
                    pages.put(rs.getInt(1), rs.getString(2));
                });
        return pages;
    }

    private static MapSqlParameterSource key(TenantId tenant, DocumentId document) {
        return new MapSqlParameterSource().addValue("tenant", UUID.fromString(tenant.toString()))
                .addValue("document", UUID.fromString(document.toString()));
    }
}
