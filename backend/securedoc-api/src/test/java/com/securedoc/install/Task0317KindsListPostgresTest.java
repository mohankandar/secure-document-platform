package com.securedoc.install;

import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.kinds.KindsList;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcCaseKindsListVersion;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcRedactionCatalogStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0317 on a real PostgreSQL, with the app's own account after the schema step: changelog 119's
 * {@code document_packages.kinds_list_version} is written and read per case and entity; a data-only kind of the kinds
 * list is switched by key in {@code tenant_redaction_catalog}. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class Task0317KindsListPostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_kl_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static NamedParameterJdbcTemplate runtime;
    private static JdbcTemplate owner;
    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID OTHER_TENANT = UUID.randomUUID();

    @BeforeAll
    static void create() throws Exception {
        db = ThrowawayDatabase.create("kindslist");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        runtime = new NamedParameterJdbcTemplate(new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD));
        owner = new JdbcTemplate(new DriverManagerDataSource(db.url, db.user, db.password));
        for (UUID tenant : new UUID[] {TENANT, OTHER_TENANT}) {
            owner.update("insert into tenants (id, name, slug, status, created_at, updated_at) values (?, ?, ?, 'ACTIVE',"
                    + " now(), now())", tenant, "T" + tenant, "t" + tenant.toString().substring(0, 8));
        }
    }

    @AfterAll
    static void drop() throws Exception {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @Test
    void theCaseKeepsTheVersionOfTheKindsListThatSearchedIt() {
        UUID aCase = aCase(TENANT);
        JdbcCaseKindsListVersion versions = new JdbcCaseKindsListVersion(runtime);
        assertEquals(Optional.empty(), versions.of(TenantId.of(TENANT), PackageId.of(aCase)), "before 0317: empty");
        versions.record(TenantId.of(TENANT), PackageId.of(aCase), "2026.12.1");
        assertEquals(Optional.of("2026.12.1"), versions.of(TenantId.of(TENANT), PackageId.of(aCase)));
        versions.record(TenantId.of(TENANT), PackageId.of(aCase), "2026.12.2");
        assertEquals(Optional.of("2026.12.2"), versions.of(TenantId.of(TENANT), PackageId.of(aCase)), "latest search");

        versions.record(TenantId.of(OTHER_TENANT), PackageId.of(aCase), "9999.1.1");
        assertEquals(Optional.of("2026.12.2"), versions.of(TenantId.of(TENANT), PackageId.of(aCase)),
                "another entity never writes this case");
        assertEquals(Optional.empty(), versions.of(TenantId.of(OTHER_TENANT), PackageId.of(aCase)));
    }

    @Test
    void aDataOnlyKindIsSwitchedByItsKey() throws Exception {
        JdbcRedactionCatalogStore store = new JdbcRedactionCatalogStore(runtime, withMedicalRecordNumber());
        assertEquals(Set.of(), store.enabled(TenantId.of(TENANT)));
        store.save(TenantId.of(TENANT), Set.of("MEDICAL_RECORD_NUMBER"), Instant.now());
        assertEquals(Set.of("MEDICAL_RECORD_NUMBER"), store.enabled(TenantId.of(TENANT)));
        assertEquals(Set.of(), store.enabled(TenantId.of(OTHER_TENANT)));
        assertEquals("REMOVE_FULLY", owner.queryForObject("select style from tenant_redaction_catalog where tenant_id = ?"
                + " and kind_key = 'MEDICAL_RECORD_NUMBER'", String.class, TENANT));
        store.save(TenantId.of(TENANT), Set.of(), Instant.now());
        assertEquals(Set.of(), store.enabled(TenantId.of(TENANT)));
        assertEquals(1, owner.queryForObject("select count(*) from tenant_redaction_catalog where tenant_id = ?"
                + " and kind_key = 'MEDICAL_RECORD_NUMBER'", Integer.class, TENANT), "one row, now off");

        // The shipped list has no data-only kind: its store reads no such row and writes none.
        JdbcRedactionCatalogStore shipped = new JdbcRedactionCatalogStore(runtime);
        store.save(TenantId.of(TENANT), Set.of("MEDICAL_RECORD_NUMBER"), Instant.now());
        assertEquals(Set.of(), shipped.enabled(TenantId.of(TENANT)));
    }

    private static UUID aCase(UUID tenant) {
        UUID id = UUID.randomUUID();
        owner.update("insert into document_packages (id, tenant_id, package_type, status, created_by, created_at,"
                + " updated_at) values (?, ?, 'MANUAL_UPLOAD', 'PROCESSING', ?, now(), now())", id, tenant, UUID.randomUUID());
        return id;
    }

    private static KindsList withMedicalRecordNumber() throws Exception {
        Properties p = new Properties();
        try (var in = KindsList.class.getClassLoader().getResourceAsStream(KindsList.RESOURCE)) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        p.setProperty("kinds.order", p.getProperty("kinds.order") + "|MEDICAL_RECORD_NUMBER");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.name", "Medical record number");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.group", "health");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.detection", "pattern");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.finders", "pattern");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.proof", "label-only");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.shapes", "AA-N{7}");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.whose", "person");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.default", "off");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.suggested", "off");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.locked", "false");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.styles", "remove");
        return KindsList.read(p);
    }
}
