package com.securedoc.platform.infrastructure.pipeline;

import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.application.settings.engine.EngineChoice;
import com.securedoc.platform.application.settings.engine.EngineProfile;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcEngineProfiles;
import liquibase.Contexts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0351 (changelog 126): engine profiles are written once and never changed; the newest is current; a change based
 * on an old profile is refused; a case keeps the profile it started with.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class EngineProfilesPostgresTest {

    private static Map<EngineChoice, String> choices(String clerk, String model) {
        Map<EngineChoice, String> c = new EnumMap<>(EngineChoice.class);
        c.put(EngineChoice.CLERK, clerk);
        c.put(EngineChoice.TEXT_AI_MODEL, model);
        c.put(EngineChoice.MANAGER_REREAD, EngineChoice.FULL_READ);
        return c;
    }

    @Test
    void theFirstProfileIsWrittenOnceFromTheInstallAndThenEachChangeIsANewCurrentProfile() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("engineprofiles")) {
            EngineProfiles profiles = new JdbcEngineProfiles(db.jdbc());
            assertTrue(profiles.current().isEmpty(), "none before the first start");

            EngineProfile first = profiles.firstIfNone(choices(EngineChoice.OFF, "text-a"));
            assertEquals(EngineProfile.FROM_INSTALL, first.createdBy());
            assertEquals(first.id(), profiles.firstIfNone(choices(EngineChoice.ON, "other")).id(),
                    "a second start writes nothing");

            EngineProfile second = profiles.add(choices(EngineChoice.ON, "text-b"), "actor-1", first.id());
            assertEquals(second.id(), profiles.current().orElseThrow().id());
            assertEquals(EngineChoice.ON, profiles.current().orElseThrow().value(EngineChoice.CLERK));
            assertEquals("text-b", profiles.byId(second.id()).orElseThrow().value(EngineChoice.TEXT_AI_MODEL));
            assertEquals("text-a", profiles.byId(first.id()).orElseThrow().value(EngineChoice.TEXT_AI_MODEL),
                    "the old profile is unchanged");
            assertEquals(EngineChoice.DOCTR, second.value(EngineChoice.SCAN_READER), "a choice not held: its default");

            assertThrows(EngineProfiles.StaleProfile.class,
                    () -> profiles.add(choices(EngineChoice.OFF, "text-c"), "actor-2", first.id()),
                    "a change based on an old profile is refused");
            assertEquals(2, count(db.jdbc()), "nothing written by the refused change");
        }
    }

    @Test
    void theDatabaseRefusesTwoProfilesReplacingTheSameOneAndASecondFirstProfile() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("engineprofilesunique")) {
            NamedParameterJdbcTemplate jdbc = db.jdbc();
            UUID first = UUID.randomUUID();
            insert(jdbc, first, null);
            assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> insert(jdbc, UUID.randomUUID(), null),
                    "only one first profile");
            insert(jdbc, UUID.randomUUID(), first);
            assertThrows(org.springframework.dao.DuplicateKeyException.class,
                    () -> insert(jdbc, UUID.randomUUID(), first), "two changes from the same profile: one is refused");
        }
    }

    @Test
    void aCaseKeepsTheProfileItStartedWith() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("engineprofilescase")) {
            EngineProfiles profiles = new JdbcEngineProfiles(db.jdbc());
            TenantId tenant = TenantId.generate();
            PackageId before = caseOf(db.jdbc(), tenant);
            profiles.stampCase(tenant, before);
            assertTrue(profiles.ofCase(tenant, before).isEmpty(), "no profile yet: the case runs on the install's settings");

            EngineProfile first = profiles.firstIfNone(choices(EngineChoice.OFF, "text-a"));
            PackageId running = caseOf(db.jdbc(), tenant);
            profiles.stampCase(tenant, running);
            EngineProfile second = profiles.add(choices(EngineChoice.ON, "text-b"), "actor-1", first.id());
            profiles.stampCase(tenant, running);
            assertEquals(first.id(), profiles.ofCase(tenant, running).orElseThrow().id(),
                    "a case already started keeps its profile, also when it is started again");

            PackageId fresh = caseOf(db.jdbc(), tenant);
            profiles.stampCase(tenant, fresh);
            assertEquals(second.id(), profiles.ofCase(tenant, fresh).orElseThrow().id(), "a new case takes the new one");
            assertTrue(profiles.ofCase(TenantId.generate(), fresh).isEmpty(), "another entity never reads it");
        }
    }

    @Test
    void aChoiceThisReleaseDoesNotKnowIsLeftOutWhenRead() throws Exception {
        try (PostgresTestDatabase db = PostgresTestDatabase.migrated("engineprofilesunknown")) {
            UUID id = UUID.randomUUID();
            db.jdbc().update("""
                    insert into engine_profiles (id, replaces_id, choices, created_at, created_by)
                    values (:id, null, '{"clerk":"on","a-later-choice":"x"}', now(), 'actor')
                    """, new MapSqlParameterSource("id", id));
            EngineProfile read = new JdbcEngineProfiles(db.jdbc()).byId(id).orElseThrow();
            assertEquals(Map.of(EngineChoice.CLERK, EngineChoice.ON), read.choices());
        }
    }

    /** As the audit trail (AuditRecordsAppendOnlyPostgresTest): an ordinary role that ran the changelog itself. */
    @Test
    void theAppsUserMayAddAndReadProfilesButNeverChangeOrDeleteThem() throws Exception {
        String adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        String adminUser = System.getenv("LEXAVAULT_TEST_PG_USER");
        String adminPassword = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String role = "lv_t_app_" + suffix;
        String name = "lv_t_engine_" + suffix;
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        String password = HexFormat.of().formatHex(random);
        try (Connection admin = DriverManager.getConnection(adminUrl, adminUser, adminPassword);
             Statement s = admin.createStatement()) {
            s.execute("CREATE ROLE " + role + " LOGIN NOSUPERUSER PASSWORD '" + password + "'");
            s.execute("CREATE DATABASE " + name + " OWNER " + role);
        }
        String url = adminUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
        try {
            try (Connection app = DriverManager.getConnection(url, role, password)) {
                PostgresTestDatabase.liquibase(app).update(new Contexts());
            }
            try (Connection app = DriverManager.getConnection(url, role, password);
                 Statement s = app.createStatement()) {
                String id = UUID.randomUUID().toString();
                s.execute("INSERT INTO engine_profiles (id, choices, created_at, created_by) VALUES ('" + id
                        + "', '{}', now(), 'actor')");
                for (String change : new String[]{
                        "UPDATE engine_profiles SET choices = '{\"clerk\":\"on\"}' WHERE id = '" + id + "'",
                        "DELETE FROM engine_profiles WHERE id = '" + id + "'",
                        "TRUNCATE engine_profiles"}) {
                    SQLException refused = assertThrows(SQLException.class, () -> s.execute(change), change);
                    assertEquals("42501", refused.getSQLState(), "refused by the database's privileges: " + change);
                }
            }
        } finally {
            try (Connection admin = DriverManager.getConnection(adminUrl, adminUser, adminPassword);
                 Statement s = admin.createStatement()) {
                s.execute("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
                s.execute("DROP ROLE IF EXISTS " + role);
            }
        }
    }

    private static void insert(NamedParameterJdbcTemplate jdbc, UUID id, UUID replaces) {
        jdbc.update("""
                insert into engine_profiles (id, replaces_id, choices, created_at, created_by)
                values (:id, :replaces, '{}', now(), 'actor')
                """, new MapSqlParameterSource("id", id).addValue("replaces", replaces));
    }

    private static int count(NamedParameterJdbcTemplate jdbc) {
        Integer n = jdbc.getJdbcTemplate().queryForObject("select count(*) from engine_profiles", Integer.class);
        return n == null ? 0 : n;
    }

    private static PackageId caseOf(NamedParameterJdbcTemplate jdbc, TenantId tenant) {
        if (jdbc.queryForObject("select count(*) from tenants where id = :t", new MapSqlParameterSource("t", tenant.value()),
                Integer.class) == 0) TestRows.tenant(jdbc, tenant);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into document_packages (id, tenant_id, package_type, status, created_by, created_at, updated_at)
                values (:id, :t, 'FOLDER_INTAKE', 'PROCESSING', gen_random_uuid(), :at, :at)""",
                new MapSqlParameterSource("id", id).addValue("t", tenant.value())
                        .addValue("at", Timestamp.from(Instant.now())));
        assertNull(jdbc.queryForObject("select engine_profile_id from document_packages where id = :id",
                new MapSqlParameterSource("id", id), UUID.class));
        return PackageId.of(id);
    }
}
