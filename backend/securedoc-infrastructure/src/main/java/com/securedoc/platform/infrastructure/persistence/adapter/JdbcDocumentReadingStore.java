package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.DocumentReadingStore;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Task 0263 part 2 (migration 107): {@code documents.reading} and {@code documents.reading_fallback_pages}, and the
 * per-entity, per-day count in {@code reading_fallback_days}. Readings and counts only, never page text. Internal only.
 */
@Repository
public class JdbcDocumentReadingStore implements DocumentReadingStore {

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcDocumentReadingStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    // Its own transaction: recording never takes the step's work down with it.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(TenantId tenant, DocumentId document, ReadingScope.Tally tally, Instant at) {
        if (tally.none()) return;
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("tenant", UUID.fromString(tenant.toString()))
                .addValue("document", UUID.fromString(document.toString()))
                .addValue("reading", tally.reading())
                .addValue("fallback", tally.fallback())
                .addValue("day", Date.valueOf(at.atZone(ZoneOffset.UTC).toLocalDate()));
        // A document read one way in one step and another way in a later one is MIXED.
        jdbc.update("""
                update documents set
                    reading = case when reading is null or reading = :reading then :reading else 'MIXED' end,
                    reading_fallback_pages = reading_fallback_pages + :fallback
                where id = :document and tenant_id = :tenant""", p);
        if (tally.fallback() > 0) {
            jdbc.update("""
                    insert into reading_fallback_days (tenant_id, day, pages) values (:tenant, :day, :fallback)
                    on conflict (tenant_id, day) do update set pages = reading_fallback_days.pages + excluded.pages""", p);
        }
    }

    /** One entity's fallback page readings on one day (UTC); 0 when none. For tests and support queries. */
    public int fallbackPages(TenantId tenant, java.time.LocalDate day) {
        Integer pages = jdbc.query("select pages from reading_fallback_days where tenant_id = :tenant and day = :day",
                new MapSqlParameterSource().addValue("tenant", UUID.fromString(tenant.toString()))
                        .addValue("day", Date.valueOf(day)),
                rs -> rs.next() ? rs.getInt(1) : 0);
        return pages == null ? 0 : pages;
    }
}
