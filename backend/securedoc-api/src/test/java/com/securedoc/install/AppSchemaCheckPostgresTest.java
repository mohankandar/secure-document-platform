package com.securedoc.install;

import com.securedoc.platform.api.config.AppSchemaCheck;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;
import java.io.OutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task 0276 on PostgreSQL: the start check reads the changelog history as the app's everyday account (the schema step's
 * {@code --runtime-user}), and decides as SCHEMA_STEP.md's expand/contract rule says. Both switch positions; fail closed
 * for an account without the right. Throwaway server only (LEXAVAULT_TEST_PG_URL); the database is made and dropped here.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AppSchemaCheckPostgresTest {

    private static ThrowawayDatabase db;
    private static final String RUNTIME_USER = "lv_rt_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String OTHER_USER = "lv_no_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("appschema");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        db.onServer("create role " + OTHER_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
            db.onServer("drop role if exists " + OTHER_USER);
        }
    }

    private static DataSource as(String user) {
        return new DriverManagerDataSource(db.url, user, PASSWORD);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(value);
        return p;
    }

    private static void start(String user, String check) {
        new AppSchemaCheck(new MockEnvironment().withProperty("securedoc.schema.app-check", check), provider(as(user)),
                provider((SpringLiquibase) null)).afterPropertiesSet();
    }

    private static String refusal(String user) {
        return assertThrows(AppSchemaCheck.Refused.class, () -> start(user, "true")).code();
    }

    private static void owner(String sql) throws SQLException {
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static void newerRow(String id, String labels) throws SQLException {
        owner("insert into databasechangelog (id, author, filename, dateexecuted, orderexecuted, exectype, labels) values ('"
                + id + "', 'lexavault', 'db/changelog/999-a-newer-release.xml', now(), 100000, 'EXECUTED', "
                + (labels == null ? "null" : "'" + labels + "'") + ")");
    }

    @Test
    @Order(1)
    void theReleaseTheSchemaStepRanStartsAsTheAppsAccount() {
        assertDoesNotThrow(() -> start(RUNTIME_USER, "true"));
    }

    @Test
    @Order(2)
    void anAccountWithoutTheRightIsRefusedAndOffStartsAsBefore() {
        assertEquals("APP_SCHEMA_UNREADABLE", refusal(OTHER_USER));
        assertDoesNotThrow(() -> start(OTHER_USER, "false"));
    }

    @Test
    @Order(3)
    void aNewerReleasesExpandStepIsAcceptedAndItsContractStepRefused() throws SQLException {
        newerRow("999-01-new-table", "expand");
        assertDoesNotThrow(() -> start(RUNTIME_USER, "true"));
        newerRow("999-02-drop-old-column", null);
        assertEquals("APP_SCHEMA_NEWER", refusal(RUNTIME_USER));
        assertDoesNotThrow(() -> start(RUNTIME_USER, "false"));
        owner("delete from databasechangelog where filename = 'db/changelog/999-a-newer-release.xml'");
        assertDoesNotThrow(() -> start(RUNTIME_USER, "true"));
    }

    @Test
    @Order(4)
    void aRetiredChangesetLeftInTheHistoryIsNoReasonToRefuse() throws SQLException {
        owner("insert into databasechangelog (id, author, filename, dateexecuted, orderexecuted, exectype) values ("
                + "'037-01-retired', 'lexavault', 'db/changelog/037-r1b-shared-issuer-active-bindings.xml', now(), 100001, 'EXECUTED')");
        assertDoesNotThrow(() -> start(RUNTIME_USER, "true"));
        owner("delete from databasechangelog where id = '037-01-retired'");
    }

    @Test
    @Order(5)
    void aChangesetOfThisReleaseMissingIsAnOlderSchemaAndRefused() throws SQLException {
        // The newest changeset that is not a contract step: a missing contract step alone is a rolling patch.
        String newest = "(select max(orderexecuted) from databasechangelog"
                + " where coalesce(labels, '') not like '%contract%')";
        owner("create table lv_test_kept as select * from databasechangelog where orderexecuted = " + newest);
        owner("delete from databasechangelog where orderexecuted = " + newest);
        try {
            assertEquals("APP_SCHEMA_OLDER", refusal(RUNTIME_USER));
            assertDoesNotThrow(() -> start(RUNTIME_USER, "false"));
        } finally {
            owner("insert into databasechangelog select * from lv_test_kept");
            owner("drop table lv_test_kept");
        }
        assertDoesNotThrow(() -> start(RUNTIME_USER, "true"));
    }
}
