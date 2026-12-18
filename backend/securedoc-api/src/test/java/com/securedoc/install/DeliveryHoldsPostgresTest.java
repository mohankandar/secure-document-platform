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
 * The delivery holds table and its store, on PostgreSQL made by the schema step. Holds of each scope are kept and
 * read back in force, oldest first; lifting writes its time and who, once; nothing is deleted; the table refuses a row
 * whose scope and fields don't agree.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class DeliveryHoldsPostgresTest {

    private static final DeliveryHold.Setter OPS = DeliveryHold.Setter.PLATFORM_OPERATIONS;
    private static final DeliveryHold.Reason LEAK = DeliveryHold.Reason.SUSPECTED_LEAK;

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
                t, "ops-1", OPS, LEAK);
        DeliveryHold entity = new DeliveryHold(UUID.randomUUID(), DeliveryHold.Scope.ENTITY, TenantId.of(UUID.randomUUID()),
                null, null, null, t.plusSeconds(1), "it-1", DeliveryHold.Setter.IT_ADMIN, DeliveryHold.Reason.CUSTOMER_REQUEST);
        DeliveryHold engine = new DeliveryHold(UUID.randomUUID(), DeliveryHold.Scope.ENGINE, null, "clerk", "on", null,
                t.plusSeconds(2), "ops-2", OPS, DeliveryHold.Reason.ENGINE_PROBLEM);
        store.add(all);
        store.add(entity);
        store.add(engine);
        assertEquals(List.of(all, entity, engine), store.active(), "in force, oldest first, read back as stored");

        assertTrue(store.lift(entity.id(), t.plusSeconds(60), "it-2", DeliveryHold.Reason.OTHER));
        assertFalse(store.lift(entity.id(), t.plusSeconds(61), "it-3", DeliveryHold.Reason.OTHER), "lifted once");
        assertFalse(store.lift(UUID.randomUUID(), t, "ops-3", DeliveryHold.Reason.OTHER), "no such hold");
        assertEquals(List.of(all, engine), store.active());

        try (Connection c = db.connect(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("select count(*), count(lifted_at), max(lifted_by), max(lift_reason)"
                     + " from delivery_holds")) {
            r.next();
            assertEquals(3, r.getInt(1), "nothing deleted");
            assertEquals(1, r.getInt(2));
            assertEquals("it-2", r.getString(3));
            assertEquals("OTHER", r.getString(4));
        }
    }

    @Test
    void theTableRefusesARowWhoseScopeAndFieldsDisagree() throws Exception {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            for (String row : List.of(
                    "'ALL', gen_random_uuid(), null, null, 'PLATFORM_OPERATIONS', 'OTHER'",  // ALL with an entity
                    "'ENTITY', null, null, null, 'PLATFORM_OPERATIONS', 'OTHER'",            // ENTITY without one
                    "'ENGINE', null, 'clerk', null, 'PLATFORM_OPERATIONS', 'OTHER'",         // ENGINE without its value
                    "'ENGINE', null, 'Clerk!', 'on', 'PLATFORM_OPERATIONS', 'OTHER'",        // not a code
                    "'SOME', null, null, null, 'PLATFORM_OPERATIONS', 'OTHER'",              // no such scope
                    "'ALL', null, null, null, 'IT_ADMIN', 'OTHER'",                          // IT admin holding all
                    "'ALL', null, null, null, 'SOMEONE', 'OTHER'",                           // no such role
                    "'ALL', null, null, null, 'PLATFORM_OPERATIONS', 'a typed sentence'")) { // reason not a code
                assertThrows(SQLException.class, () -> s.execute("insert into delivery_holds (id, scope, tenant_id,"
                        + " engine_key, engine_value, set_role, set_reason, set_by, set_at) values (gen_random_uuid(), "
                        + row + ", 'ops-1', now())"), row);
            }
            s.execute("insert into delivery_holds (id, scope, set_role, set_reason, set_by, set_at) values"
                    + " (gen_random_uuid(), 'ALL', 'PLATFORM_OPERATIONS', 'OTHER', 'ops-1', now())");
            assertThrows(SQLException.class, () -> s.execute("insert into delivery_holds (id, scope, set_role, set_reason,"
                    + " set_by, set_at, lifted_at, lift_reason) values (gen_random_uuid(), 'ALL', 'PLATFORM_OPERATIONS',"
                    + " 'OTHER', 'ops-1', now(), now(), 'OTHER')"), "lifted without who");
            assertThrows(SQLException.class, () -> s.execute("insert into delivery_holds (id, scope, set_role, set_reason,"
                    + " set_by, set_at, lifted_at, lifted_by) values (gen_random_uuid(), 'ALL', 'PLATFORM_OPERATIONS',"
                    + " 'OTHER', 'ops-1', now(), now(), 'ops-2')"), "lifted without a reason");
        }
    }
}
