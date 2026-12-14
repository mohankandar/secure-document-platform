package com.securedoc.platform.scanbridge.service;

import com.securedoc.platform.scanbridge.config.ScanBridgeProperties;
import com.securedoc.platform.scanbridge.model.StartScanSessionRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0144 (REGISTER LV-002, map 16 X-2): the bridge's work and problem folders are swept of leftovers. */
class ScanBridgeFolderSweepTest {

    @TempDir
    Path temp;

    @Test
    void leftoversNoSessionOwnsAndOldProblemFilesAreSweptSessionsAndTheLockStay() throws Exception {
        ScanBridgeProperties properties = new ScanBridgeProperties();
        properties.setWorkPath(temp.resolve("work").toString());
        properties.setProblemPath(temp.resolve("problem").toString());
        Path work = Files.createDirectories(temp.resolve("work"));
        Path problem = Files.createDirectories(temp.resolve("problem"));
        FileScanSessionStore store = new FileScanSessionStore(properties, JsonMapper.builderWithJackson2Defaults().build());
        ScanSessionService sessions = new ScanSessionService(properties, store, new ScanArtifactService(store));
        sessions.recoverDurableState();
        var session = sessions.start(new StartScanSessionRequest(Map.of("contract_number", "000900009901")));

        Instant now = Instant.now();
        FileTime old = FileTime.from(now.minus(Duration.ofDays(8)));
        Path owned = work.resolve(session.sessionId().toString());
        Files.setLastModifiedTime(owned, old);
        Path orphan = Files.createDirectories(work.resolve("1b1c4a7e-0000-0000-0000-000000000001"));
        Files.writeString(orphan.resolve("scan.pdf"), "plain scan");
        Files.setLastModifiedTime(orphan, old);
        Path freshOrphan = Files.writeString(work.resolve("partial.tmp"), "still being written");
        Path lock = Files.writeString(work.resolve(".scanner-bridge.lock"), "");
        Files.setLastModifiedTime(lock, old);
        Path oldRejected = Files.writeString(problem.resolve("r1.rejected"), "x");
        Files.setLastModifiedTime(oldRejected, old);
        Path newRejected = Files.writeString(problem.resolve("r2.rejected"), "x");

        assertEquals(2, sessions.sweepFolders(now));

        assertFalse(Files.exists(orphan));
        assertFalse(Files.exists(oldRejected));
        assertTrue(Files.exists(owned), "a session's own folder stays, whatever its age");
        assertTrue(Files.exists(lock));
        assertTrue(Files.exists(freshOrphan), "younger than the longest step");
        assertTrue(Files.exists(newRejected));
    }
}
