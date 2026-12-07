package com.securedoc.platform.api.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0273: every server has its own name; a name that is set is kept. */
class NodeIdentityDefaultsTest {

    private static MockEnvironment run(MockEnvironment environment, String host) {
        new NodeIdentityDefaults(() -> host).postProcessEnvironment(environment, null);
        return environment;
    }

    @Test
    void withoutANameAServerIsNamedByItsHostAndPort() {
        var environment = run(new MockEnvironment().withProperty("server.port", "8082"), "SRV-APP01");
        assertEquals("srv-app01-8082", environment.getProperty("securedoc.logging.node-id"));
        assertEquals("srv-app01-8082", environment.getProperty("securedoc.platform-admin.watched-folder-node-id"));
    }

    @Test
    void threeServersOnOneMachineGetThreeNames() {
        var names = java.util.stream.Stream.of("8081", "8082", "8083")
                .map(port -> run(new MockEnvironment().withProperty("server.port", port), "box")
                        .getProperty("securedoc.logging.node-id"))
                .distinct().count();
        assertEquals(3, names);
    }

    @Test
    void theOldPlaceholderAndAnEmptyValueCountAsNotSet() {
        assertEquals("box-8080", run(new MockEnvironment().withProperty("securedoc.logging.node-id", "unknown"), "box")
                .getProperty("securedoc.logging.node-id"));
        assertEquals("box-8080", run(new MockEnvironment().withProperty("securedoc.logging.node-id", " "), "box")
                .getProperty("securedoc.logging.node-id"));
    }

    @Test
    void aNameThatIsSetIsKeptAndTheFolderFollowsIt() {
        var environment = run(new MockEnvironment().withProperty("securedoc.logging.node-id", "API-2"), "box");
        assertEquals("API-2", environment.getProperty("securedoc.logging.node-id"));
        assertEquals("API-2", environment.getProperty("securedoc.platform-admin.watched-folder-node-id"));
    }

    @Test
    void theFoldersOwnNameIsKept() {
        var environment = run(new MockEnvironment().withProperty("securedoc.platform-admin.watched-folder-node-id", "scan-1"), "box");
        assertEquals("scan-1", environment.getProperty("securedoc.platform-admin.watched-folder-node-id"));
        assertEquals("box-8080", environment.getProperty("securedoc.logging.node-id"));
    }

    @Test
    void aNameIsSafeForLogsAndLeases() {
        assertEquals("server-8080", NodeIdentityDefaults.derived("", "8080"));
        assertEquals("server-8080", NodeIdentityDefaults.derived(null, "8080"));
        assertEquals("my-host.corp.example-8080", NodeIdentityDefaults.derived("  My Host.corp.example ", "8080"));
        assertEquals("host-x", NodeIdentityDefaults.derived("--host x", null));
        String longest = NodeIdentityDefaults.derived("a".repeat(100), "65535");
        assertEquals(64, longest.length());
        assertTrue(longest.endsWith("-65535"));
        // The pattern the per-server notices accept (StoredNotices).
        assertTrue(longest.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}"));
    }
}
