package com.securedoc.install;

import com.securedoc.platform.application.lifecycle.hold.DeliveryHold;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.persistence.adapter.JdbcDeliveryHoldStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0361 part 2: migration 128 and its store, on PostgreSQL made by the schema step. Holds of each scope are kept and
 * read back in force, oldest first; lifting writes its time and who, once; nothing is deleted; the table refuses a row
 * whose scope and fields don't agree.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class DeliveryHoldsPostgresTest {

    private static ThrowawayDatabase db;
    private static JdbcDeliveryHoldStore store;

    @BeforeAll
    static void schema() throws Exception {
        db = ThrowawayDatabase.create("dh");
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[]{"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        store = new JdbcDeliveryHoldStore(new NamedParameterJdbcTemplate(
                new DriverManagerDataSource(db.url, db.user, db.password)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void holdsOfEachScopeAreKeptLiftedOnceAndNeverDeleted() throws Exception {
        Instant t = Instant.parse("2026-12-14T08:00:00Z");
        UUID investigation = UUID.randomUUID();
        DeliveryHold all = new DeliveryHold(UUID.randomUUID(), DeliveryHold.Scope.ALL, null, null, null, investigation,
                t, "ops-1");
        DeliveryHold entity = new DeliveryHold(UUID.randomUUID(), DeliveryHold.Scope.ENTITY, TenantId.of(UUID.randomUUID()),
                null, null, null, t.plusSeconds(1), "ops-1");
        DeliveryHold engine = new DeliveryHold(UUID.randomUUID(), DeliveryHold.Scope.ENGINE, null, "clerk", "on", null,
                t.plusSeconds(2), "ops-2");
        store.add(all);
        store.add(entity);
        store.add(engine);
        assertEquals(List.of(all, entity, engine), store.active(), "in force, oldest first, read back as stored");

        assertTrue(store.lift(entity.id(), t.plusSeconds(60), "ops-2"));
        assertFalse(store.lift(entity.id(), t.plusSeconds(61), "ops-3"), "lifted once");
        assertFalse(store.lift(UUID.randomUUID(), t, "ops-3"), "no such hold");
        assertEquals(List.of(all, engine), store.active());

        try (Connection c = db.connect(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("select count(*), count(lifted_at), max(lifted_by) from delivery_holds")) {
            r.next();
            assertEquals(3, r.getInt(1), "nothing deleted");
            assertEquals(1, r.getInt(2));
            assertEquals("ops-2", r.getString(3));
        }
    }

    @Test
    void theTableRefusesARowWhoseScopeAndFieldsDisagree() throws Exception {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            for (String row : List.of(
                    "'ALL', gen_random_uuid(), null, null",       // ALL with an entity
                    "'ENTITY', null, null, null",                 // ENTITY without one
                    "'ENGINE', null, 'clerk', null",              // ENGINE without its value
                    "'ENGINE', null, 'Clerk!', 'on'",             // not a code
                    "'SOME', null, null, null")) {                // no such scope
                assertThrows(SQLException.class, () -> s.execute("insert into delivery_holds (id, scope, tenant_id,"
                        + " engine_key, engine_value, set_by, set_at) values (gen_random_uuid(), " + row
                        + ", 'ops-1', now())"), row);
            }
            assertThrows(SQLException.class, () -> s.execute("insert into delivery_holds (id, scope, set_by, set_at,"
                    + " lifted_at) values (gen_random_uuid(), 'ALL', 'ops-1', now(), now())"), "lifted without who");
        }
    }
}
