package com.securedoc.install;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * P1-B install must 2: the installer reached the database only after it had written its files, and nothing checked
 * for PostgreSQL 16. {@code check-db} is the pre-flight: it reaches the database (DB_UNREACHABLE, exit 1) and refuses
 * any version but 16 (DB_VERSION_NOT_SUPPORTED, exit 2). Never a password or address in its output.
 */
class SchemaStepCheckDbTest {

    @Test
    void aDatabaseThatCannotBeReachedIsRefusedBeforeAnythingIsWritten() {
        ByteArrayOutputStream out = new ByteArrayOutputStream(), err = new ByteArrayOutputStream();
        int code = new SchemaStep(new PrintStream(out), new PrintStream(err)).run(new String[] {"check-db"}, Map.of(
                SchemaStep.ENV_PREFIX + "_DB_URL", "jdbc:postgresql://127.0.0.1:1/lexavault?connectTimeout=2",
                SchemaStep.ENV_PREFIX + "_DB_USER", "owner",
                SchemaStep.ENV_PREFIX + "_DB_PASSWORD", "never-printed-7731"));
        String said = err.toString(StandardCharsets.UTF_8);
        assertEquals(1, code);
        assertTrue(said.startsWith("DB_UNREACHABLE"), said);
        assertFalse((said + out.toString(StandardCharsets.UTF_8)).contains("never-printed-7731"));
    }

    @Test
    void onlyPostgresql16IsAccepted() {
        assertEquals(16, SchemaStep.postgresqlMajor("160004"));
        assertEquals(15, SchemaStep.postgresqlMajor(" 150010 "));
        assertDoesNotThrow(() -> SchemaStep.requireSupported(16));
        for (int other : new int[] {15, 17}) {
            InstallException refused = assertThrows(InstallException.class, () -> SchemaStep.requireSupported(other));
            assertEquals("DB_VERSION_NOT_SUPPORTED", refused.code());
            assertEquals(2, refused.exitCode());
        }
        for (String unreadable : new String[] {"", "abc", "9", null}) {
            assertEquals("DB_VERSION_UNKNOWN",
                    assertThrows(InstallException.class, () -> SchemaStep.postgresqlMajor(unreadable)).code());
        }
    }

    /** On a throwaway PostgreSQL 16 (LEXAVAULT_TEST_PG_URL): reached, version 16, exit 0, nothing changed. */
    @Test
    @EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
    void aReachablePostgresql16Passes() throws Exception {
        ThrowawayDatabase db = ThrowawayDatabase.create("checkdb");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int code = new SchemaStep(new PrintStream(out), new PrintStream(new ByteArrayOutputStream()))
                    .run(new String[] {"check-db"}, db.env(SchemaStep.ENV_PREFIX));
            assertEquals(0, code);
            assertTrue(out.toString(StandardCharsets.UTF_8).contains("SCHEMA_DB_CHECK reached=yes postgresql=16 needed=16"));
        } finally {
            db.close();
        }
    }
}
