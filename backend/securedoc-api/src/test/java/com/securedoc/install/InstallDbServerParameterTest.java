package com.securedoc.install;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The install commands refuse a database address that names its server in a parameter, as the app does: the driver
 * takes {@code host}/{@code PGHOST} over the address's own host, so "localhost" in front could reach another machine
 * without TLS. Nothing is connected to.
 */
class InstallDbServerParameterTest {

    private static Map<String, String> env(String url) {
        return Map.of("LEXAVAULT_SCHEMA_DB_URL", url, "LEXAVAULT_SCHEMA_DB_USER", "owner",
                "LEXAVAULT_SCHEMA_DB_PASSWORD", "made-up");
    }

    @Test
    void anAddressNamingItsServerInAParameterIsRefusedBeforeAnyConnection() {
        for (String url : new String[] {
                "jdbc:postgresql://localhost/db?PGHOST=db.remote.example",
                "jdbc:postgresql://localhost/db?host=db.remote.example",
                "jdbc:postgresql:///db?host=db.remote.example",
                "jdbc:postgresql:db?PGHOST=db.remote.example&PGPORT=6000"}) {
            InstallException refused = assertThrows(InstallException.class,
                    () -> InstallDb.fromEnvironment("LEXAVAULT_SCHEMA", env(url)), url);
            assertEquals(2, refused.exitCode(), url);
            assertEquals("DB_SETTINGS_INVALID", refused.code(), url);
            assertTrue(refused.getMessage().contains("jdbc:postgresql://server:port/database"), refused.getMessage());
            assertFalse(refused.getMessage().contains("db.remote.example"), "the address is never repeated");
        }
    }

    @Test
    void aDatabaseOnThisMachineNamedInTheAddressIsStillAccepted() {
        assertDoesNotThrow(() -> InstallDb.fromEnvironment("LEXAVAULT_SCHEMA",
                env("jdbc:postgresql://localhost:5432/lexavault")));
    }
}
