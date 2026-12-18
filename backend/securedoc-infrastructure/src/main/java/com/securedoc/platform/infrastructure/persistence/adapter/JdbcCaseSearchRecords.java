package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.find.SearchRecord;
import com.securedoc.platform.application.port.out.CaseSearchRecords;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** {@code case_search_records} (changelog 130): insert only; no statement here changes or deletes a row. */
@Repository
public class JdbcCaseSearchRecords implements CaseSearchRecords {

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public JdbcCaseSearchRecords(NamedParameterJdbcTemplate jdbc) {
        this(jdbc, Clock.systemUTC());
    }

    JdbcCaseSearchRecords(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public UUID record(TenantId tenant, PackageId caseId, DocumentId document, SearchRecord record) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into case_search_records
                    (id, tenant_id, package_id, document_id, searched_at, format_version, engines, settings)
                values (:id, :tenant, :package, :document, :at, :format, :engines, :settings)
                """, new MapSqlParameterSource("id", id)
                .addValue("tenant", tenant.value())
                .addValue("package", caseId.value())
                .addValue("document", document.value())
                .addValue("at", Timestamp.from(Instant.now(clock)))
                .addValue("format", SearchRecord.FORMAT_VERSION)
                .addValue("engines", record.enginesJson())
                .addValue("settings", record.settingsJson()));
        return id;
    }

    @Override
    public Optional<UUID> latest(TenantId tenant, DocumentId document) {
        List<UUID> found = jdbc.queryForList("""
                select id from case_search_records where tenant_id = :tenant and document_id = :document
                 order by searched_at desc, id desc limit 1
                """, new MapSqlParameterSource("tenant", tenant.value()).addValue("document", document.value()),
                UUID.class);
        return found.stream().findFirst();
    }
}
