package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.intake.watched.WatchedFolderCandidate;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Task 0274: where an entity's own watched folder may be, and the engine reading it. Fail closed. */
class Task0274WatchedFolderPathsTest {

    @TempDir
    Path temp;

    private Path base() throws IOException {
        return Files.createDirectories(temp.resolve("entities"));
    }

    @Test
    void aFolderInsideABaseIsAllowed_theBaseItselfOutsideAndDotDotAreNot() throws IOException {
        Path base = base();
        List<Path> bases = List.of(base);
        assertEquals(Optional.empty(), WatchedFolderPaths.refusal(base.resolve("north").toString(), bases, List.of()),
                "a folder not made yet may be saved");
        assertEquals(Optional.of(WatchedFolderPaths.A_BASE), WatchedFolderPaths.refusal(base.toString(), bases, List.of()));
        assertEquals(Optional.of(WatchedFolderPaths.OUTSIDE),
                WatchedFolderPaths.refusal(temp.resolve("elsewhere").toString(), bases, List.of()));
        assertEquals(Optional.of(WatchedFolderPaths.NOT_A_PATH),
                WatchedFolderPaths.refusal(base.resolve("north").resolve("..").resolve("..").toString(), bases, List.of()));
        assertEquals(Optional.of(WatchedFolderPaths.NOT_A_PATH), WatchedFolderPaths.refusal(" ", bases, List.of()));
    }

    @Test
    void withNoBaseSetNoEntityMaySetAFolder() {
        assertEquals(Optional.of(WatchedFolderPaths.NO_BASE),
                WatchedFolderPaths.refusal(temp.resolve("x").toString(), List.of(), List.of()));
        assertTrue(new WatchedFolderPaths(new WatchedFolderProperties(), new Repository(List.of()))
                .refusal(TenantId.generate(), IntegrationConnectionId.generate(), temp.resolve("x").toString()).isPresent());
    }

    @Test
    void anotherFolder_insideOrHoldingIt_orTheInstalledOne_isRefused() throws IOException {
        Path base = base();
        WatchedFolderProperties properties = properties(base);
        properties.setEnabled(true);
        properties.setRootPath(base.resolve("installed").toString());
        IntegrationConnection north = folder(TenantId.generate(), base.resolve("north").toString());
        WatchedFolderPaths rule = new WatchedFolderPaths(properties, new Repository(List.of(north)));
        TenantId south = TenantId.generate();
        IntegrationConnectionId southId = IntegrationConnectionId.generate();

        assertEquals(Optional.empty(), rule.refusal(south, southId, base.resolve("south").toString()));
        assertEquals(Optional.of(WatchedFolderPaths.SHARED), rule.refusal(south, southId, base.resolve("north").toString()));
        assertEquals(Optional.of(WatchedFolderPaths.SHARED),
                rule.refusal(south, southId, base.resolve("north").resolve("inner").toString()));
        assertEquals(Optional.of(WatchedFolderPaths.SHARED), rule.refusal(south, southId, base.resolve("installed").toString()));
        assertEquals(Optional.empty(), rule.refusal(north.tenantId(), north.id(), base.resolve("north").toString()),
                "a folder never overlaps itself");
        properties.setEnabled(false);
        assertEquals(Optional.empty(), rule.refusal(south, southId, base.resolve("installed").toString()),
                "the installed folder counts only while it is read");
    }

    @Test
    void aFolderThroughAJunctionIsRefused() throws Exception {
        assumeTrue(System.getProperty("os.name", "").toLowerCase().contains("win"), "junctions are Windows");
        Path base = base();
        Path target = Files.createDirectories(temp.resolve("outside"));
        Path junction = base.resolve("j");
        Process mklink = new ProcessBuilder("cmd", "/c", "mklink", "/J", junction.toString(), target.toString())
                .redirectErrorStream(true).start();
        mklink.getInputStream().readAllBytes();
        assumeTrue(mklink.waitFor() == 0 && Files.exists(junction), "mklink /J not available here");
        assertEquals(Optional.of(WatchedFolderPaths.LINK),
                WatchedFolderPaths.refusal(junction.resolve("drops").toString(), List.of(base), List.of()));
        assertEquals(Optional.of(WatchedFolderPaths.LINK), WatchedFolderPaths.refusal(junction.toString(), List.of(base), List.of()));
        Files.delete(junction);
    }

    @Test
    void aSymbolicLinkIsRefused() throws IOException {
        Path base = base();
        Path target = Files.createDirectories(temp.resolve("outside-link"));
        try {
            Files.createSymbolicLink(base.resolve("l"), target);
        } catch (IOException | UnsupportedOperationException | SecurityException notAllowedHere) {
            assumeTrue(false, "this machine does not let the test make a link");
        }
        assertEquals(Optional.of(WatchedFolderPaths.LINK),
                WatchedFolderPaths.refusal(base.resolve("l").toString(), List.of(base), List.of()));
    }

    @Test
    void theEngineReadsAnEntitysFolder_evenWithTheInstalledFolderSwitchedOff() throws IOException {
        Path base = base();
        Path own = Files.createDirectories(base.resolve("north"));
        Files.createDirectories(own.resolve("drop-1"));
        WatchedFolderProperties properties = properties(base);
        properties.setEnabled(false);
        properties.setRootPath(temp.resolve("installed-not-there").toString());
        assertEquals(List.of(), new LocalWatchedFolderSourceAdapter(properties).discover(), "the installed one stays off");
        List<WatchedFolderCandidate> found = LocalWatchedFolderSourceAdapter.forRoot(properties, own).discover();
        assertEquals(1, found.size());
        assertEquals("drop-1", found.getFirst().sourceReference());
        assertFalse(found.getFirst().triggerPresent());
    }

    @Test
    void theInstallGuidesEnvironmentNamesReachTheSettings() {
        // docs/install/INSTALL.md 5.1 names these two variables.
        var source = new org.springframework.core.env.SystemEnvironmentPropertySource("env", java.util.Map.of(
                "SECUREDOC_INTAKE_WATCHED_FOLDER_PER_ENTITY", "true",
                "SECUREDOC_INTAKE_WATCHED_FOLDER_ALLOWED_ROOTS", "D:/a,D:/b"));
        var binder = new org.springframework.boot.context.properties.bind.Binder(
                org.springframework.boot.context.properties.source.ConfigurationPropertySources.from(source));
        WatchedFolderProperties bound = binder.bind("securedoc.intake.watched-folder", WatchedFolderProperties.class).get();
        assertTrue(bound.isPerEntity());
        assertEquals(List.of("D:/a", "D:/b"), bound.getAllowedRoots());
    }

    // --------------------------------------------------------------------------------------------- helpers

    private static WatchedFolderProperties properties(Path base) {
        WatchedFolderProperties properties = new WatchedFolderProperties();
        properties.setAllowedRoots(new ArrayList<>(List.of(base.toString())));
        return properties;
    }

    static IntegrationConnection folder(TenantId tenant, String path) {
        return IntegrationConnection.create(tenant, "Folder", null, IntegrationPurpose.INGESTION_SOURCE,
                IntegrationDirection.INBOUND, IntegrationProviderType.WATCHED_FOLDER, IntegrationAuthenticationType.NONE, null,
                null, path, null, null, null, null, null, null, null, IntegrationAcknowledgementMode.NONE, true, Instant.now());
    }

    private record Repository(List<IntegrationConnection> folders) implements IntegrationConnectionRepository {
        @Override public List<IntegrationConnection> findEnabledWatchedFolders() { return folders; }
        @Override public List<IntegrationConnection> findByTenantId(TenantId tenantId) { return List.of(); }
        @Override public Optional<IntegrationConnection> findByTenantIdAndId(TenantId tenantId, IntegrationConnectionId id) { return Optional.empty(); }
        @Override public Optional<IntegrationConnection> findEnabledPushSourceByTenantIdAndClientPrincipal(TenantId t, String c) { return Optional.empty(); }
        @Override public Optional<IntegrationConnection> findEnabledScannerSourceByTenantIdAndClientPrincipal(TenantId t, String c) { return Optional.empty(); }
        @Override public boolean existsByTenantIdAndNameIgnoreCase(TenantId t, String n, IntegrationConnectionId e) { return false; }
        @Override public boolean existsByTenantIdAndClientPrincipal(TenantId t, String c, IntegrationConnectionId e) { return false; }
        @Override public boolean saveHealth(IntegrationConnection connection) { save(connection); return true; }
        @Override public void save(IntegrationConnection connection) { }
    }
}
