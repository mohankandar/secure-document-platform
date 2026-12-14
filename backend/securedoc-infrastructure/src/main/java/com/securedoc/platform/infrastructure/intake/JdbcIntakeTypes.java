package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.port.out.CaseIntakeTypes;
import com.securedoc.platform.application.port.out.SourceIntakeTypes;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.intake.IntakeType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0307 (R12): intake types of sources (integration_connections.intake_type, and watched_folder_settings.intake_type
 * for the installed folder) and of cases (document_packages.intake_type). Changelog 110.
 */
@Component
public class JdbcIntakeTypes implements SourceIntakeTypes, CaseIntakeTypes {
    static final String FOLDER_PREFIX = "folder:";
    private final NamedParameterJdbcTemplate jdbc;

    public JdbcIntakeTypes(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public IntakeType of(TenantId tenantId, String sourceKey) {
        if (sourceKey == null || sourceKey.isBlank()) return IntakeType.LIVE;
        List<String> rows;
        if (sourceKey.startsWith(FOLDER_PREFIX)) {
            rows = jdbc.queryForList("select intake_type from watched_folder_settings where tenant_id=:tenant and folder_key=:folder",
                    new MapSqlParameterSource("tenant", tenantId.value()).addValue("folder", sourceKey.substring(FOLDER_PREFIX.length())),
                    String.class);
        } else {
            Optional<UUID> id = connectionId(sourceKey);
            if (id.isEmpty()) return IntakeType.LIVE;
            rows = jdbc.queryForList("select intake_type from integration_connections where tenant_id=:tenant and id=:id",
                    new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", id.get()), String.class);
        }
        return rows.isEmpty() ? IntakeType.LIVE : IntakeType.fromStored(rows.get(0));
    }

    @Override
    public boolean set(TenantId tenantId, String sourceKey, IntakeType type, ActorId by) {
        if (sourceKey == null || type == null) return false;
        if (sourceKey.startsWith(FOLDER_PREFIX)) {
            MapSqlParameterSource p = new MapSqlParameterSource("tenant", tenantId.value())
                    .addValue("folder", sourceKey.substring(FOLDER_PREFIX.length())).addValue("type", type.name())
                    .addValue("actor", by == null ? null : by.value()).addValue("at", Timestamp.from(Instant.now()));
            int updated = jdbc.update("update watched_folder_settings set intake_type=:type, updated_by=:actor, updated_at=:at"
                    + " where tenant_id=:tenant and folder_key=:folder", p);
            if (updated == 0) {
                jdbc.update("insert into watched_folder_settings (tenant_id, folder_key, intake_type, updated_by, updated_at)"
                        + " values (:tenant, :folder, :type, :actor, :at)", p);
            }
            return true;
        }
        Optional<UUID> id = connectionId(sourceKey);
        return id.isPresent() && jdbc.update("update integration_connections set intake_type=:type"
                + " where tenant_id=:tenant and id=:id and purpose='INGESTION_SOURCE'",
                new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", id.get()).addValue("type", type.name())) == 1;
    }

    @Override
    public IntakeType of(TenantId tenantId, PackageId packageId) {
        List<String> rows = jdbc.queryForList("select intake_type from document_packages where tenant_id=:tenant and id=:id",
                new MapSqlParameterSource("tenant", tenantId.value()).addValue("id", packageId.value()), String.class);
        if (rows.isEmpty()) throw new IllegalStateException("Case not found for its intake type");
        return IntakeType.fromStored(rows.get(0));
    }

    private static Optional<UUID> connectionId(String key) {
        try {
            return Optional.of(UUID.fromString(key.trim()));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }
}
