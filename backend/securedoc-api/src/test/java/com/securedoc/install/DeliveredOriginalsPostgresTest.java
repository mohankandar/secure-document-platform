package com.securedoc.install;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcDeliveredOriginals;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A file already delivered is found by its SHA-256 among the entity's own delivered cases only, on a throwaway PostgreSQL
 * the install's schema step made (which also makes the index the search uses).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class DeliveredOriginalsPostgresTest {

    private static final String SUM = "a".repeat(64);

    private static ThrowawayDatabase db;
    private static NamedParameterJdbcTemplate jdbc;

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("delivered");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        jdbc = new NamedParameterJdbcTemplate(new DriverManagerDataSource(db.url, db.user, db.password));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void aFileIsFoundInTheEntitysDeliveredCaseOnly() throws Exception {
        TenantId tenant = tenant();
        PackageId delivered = aCase(tenant, true, SUM);
        PackageId notDelivered = aCase(tenant, false, "b".repeat(64));
        PackageId filling = aCase(tenant, false, null);
        JdbcDeliveredOriginals originals = new JdbcDeliveredOriginals(jdbc);

        assertEquals(Optional.of(delivered), originals.deliveredCaseHolding(tenant, Checksum.sha256(SUM), filling));
        assertEquals(Optional.of(delivered), originals.deliveredCaseHolding(tenant, Checksum.sha256(SUM.toUpperCase()),
                filling), "the same hex in capitals");
        assertEquals(Optional.empty(), originals.deliveredCaseHolding(tenant, Checksum.sha256("b".repeat(64)), filling),
                "a case not delivered");
        assertEquals(Optional.empty(), originals.deliveredCaseHolding(tenant, Checksum.sha256(SUM), delivered),
                "the case being filled is left to its own rule");
        assertEquals(Optional.empty(), originals.deliveredCaseHolding(tenant(), Checksum.sha256(SUM), filling),
                "another entity's cases are never read");
        assertEquals(Optional.empty(), originals.deliveredCaseHolding(tenant, Checksum.of("MD5", SUM), filling));
        assertTrue(notDelivered != null);
    }

    @Test
    void theSearchHasItsIndex() {
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from pg_indexes
                 where tablename = 'documents' and indexname = 'idx_documents_tenant_checksum'
                   and indexdef like '%(tenant_id, checksum_value)%'
                """, new MapSqlParameterSource(), Integer.class));
    }

    private static TenantId tenant() throws SQLException {
        TenantId tenant = TenantId.of(UUID.randomUUID());
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into tenants (id, name, slug, status, created_at, updated_at) values ('" + tenant.value()
                    + "', 'Made-up entity', 'made-up-" + tenant.value() + "', 'ACTIVE', now(), now())");
        }
        return tenant;
    }

    private static PackageId aCase(TenantId tenant, boolean delivered, String sum) throws SQLException {
        PackageId id = PackageId.of(UUID.randomUUID());
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at,"
                    + " updated_at) values ('" + id.value() + "', '" + tenant.value() + "', 'MANUAL_UPLOAD', '"
                    + (delivered ? "COMPLETED" : "PROCESSING") + "', '" + UUID.randomUUID() + "', now(), now())");
            if (sum != null) {
                s.executeUpdate("insert into documents (id, tenant_id, package_id, file_name, mime_type, size_bytes,"
                        + " checksum_algorithm, checksum_value, document_type, status, created_at, updated_at) values ('"
                        + UUID.randomUUID() + "', '" + tenant.value() + "', '" + id.value() + "', 'a.pdf', 'application/pdf',"
                        + " 1, 'SHA-256', '" + sum + "', 'PDF', 'COMPLETED', now(), now())");
            }
            s.executeUpdate("insert into package_lifecycles (package_id, tenant_id, last_exported_at, updated_at) values ('"
                    + id.value() + "', '" + tenant.value() + "', " + (delivered ? "now()" : "null") + ", now())");
        }
        return id;
    }
}
