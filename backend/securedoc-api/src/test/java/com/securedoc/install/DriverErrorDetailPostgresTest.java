package com.securedoc.install;

import com.securedoc.platform.application.error.DatabaseFailure;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A database refusal never writes a customer value into the log: the app's connection asks PostgreSQL's driver to leave
 * the server's detail ({@code Key (col)=(value)}, {@code Failing row contains (...)}) out of the failure's message,
 * the driver's own error line is off, and LexaVault's failure line names the constraint, never the value. The
 * connection settings are read from the app's own {@code application.yml}. Throwaway server only (LEXAVAULT_TEST_PG_URL).
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class DriverErrorDetailPostgresTest {

    private static final String VALUE = "Contract-4417-NOT-IN-ANY-LOG";
    private static ThrowawayDatabase db;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("detail");
        try (Connection c = db.connect(); Statement s = c.createStatement()) {
            s.execute("create table refusals (name text constraint refusals_name_unique unique,"
                    + " size int constraint refusals_size_positive check (size > 0))");
            s.execute("insert into refusals (name, size) values ('" + VALUE + "', 1)");
        }
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) db.close();
    }

    @Test
    void theAppsConnectionLeavesTheServerDetailOutAndTheDriverLineIsOff() throws IOException {
        Properties connection = appConnectionProperties();
        assertEquals("false", connection.getProperty("logServerErrorDetail"), "application.yml must turn the detail off");
        assertEquals("OFF", appSetting("logging.level.org.hibernate.orm.jdbc.error"),
                "the driver's own error line is off: its message is the server's");
    }

    @Test
    void aDuplicateKeyIsRefusedWithoutItsValueAndNamesItsConstraint() throws Exception {
        SQLException refused = refused("insert into refusals (name, size) values ('" + VALUE + "', 2)");
        assertEquals("23505", refused.getSQLState());
        assertNoValue(refused);
        DatabaseFailure failure = DatabaseFailure.of(refused).orElseThrow();
        assertEquals("refusals_name_unique", failure.constraint());
        assertEquals("refusals", failure.table());
        assertFalse(failure.logText().contains(VALUE), failure.logText());
    }

    @Test
    void aBrokenCheckIsRefusedWithoutTheRowAndNamesItsConstraint() throws Exception {
        SQLException refused = refused("insert into refusals (name, size) values ('" + VALUE + "-2', -1)");
        assertEquals("23514", refused.getSQLState());
        assertNoValue(refused);
        DatabaseFailure failure = DatabaseFailure.of(refused).orElseThrow();
        assertEquals("refusals_size_positive", failure.constraint());
        assertEquals("type=PSQLException sqlState=23514 table=refusals constraint=refusals_size_positive",
                failure.logText());
    }

    private static SQLException refused(String sql) throws IOException {
        Properties properties = appConnectionProperties();
        properties.setProperty("user", db.user);
        properties.setProperty("password", db.password);
        return assertThrows(SQLException.class, () -> {
            try (Connection c = DriverManager.getConnection(db.url, properties); Statement s = c.createStatement()) {
                s.executeUpdate(sql);
            }
        });
    }

    /** What the log could print of the failure: its message, its text, and the next exceptions'. */
    private static void assertNoValue(SQLException refused) {
        for (SQLException e = refused; e != null; e = e.getNextException()) {
            assertFalse(String.valueOf(e.getMessage()).contains(VALUE), e.getMessage());
            assertFalse(e.toString().contains(VALUE), e.toString());
            assertFalse(String.valueOf(e.getMessage()).contains("Failing row"), e.getMessage());
        }
    }

    /** The driver settings the app's connection pool passes on: {@code spring.datasource.hikari.data-source-properties.*}. */
    private static Properties appConnectionProperties() throws IOException {
        String prefix = "spring.datasource.hikari.data-source-properties.";
        Properties properties = new Properties();
        EnumerablePropertySource<?> app = firstDocument();
        for (String name : app.getPropertyNames()) {
            if (name.startsWith(prefix)) properties.setProperty(name.substring(prefix.length()), String.valueOf(app.getProperty(name)));
        }
        return properties;
    }

    private static String appSetting(String name) throws IOException {
        Object value = firstDocument().getProperty(name);
        return value == null ? null : value.toString();
    }

    /** The first document of application.yml: the settings every profile starts from. */
    private static EnumerablePropertySource<?> firstDocument() throws IOException {
        List<PropertySource<?>> documents =
                new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        return (EnumerablePropertySource<?>) documents.get(0);
    }
}
