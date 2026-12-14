package com.securedoc.platform.infrastructure.ocr.readingservice;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0270: the app starts the reading service again while it is down: bounded, spaced, only on this machine. */
class Task0270ReadingServiceRestartTest {

    @TempDir
    Path folder;

    private Instant now = Instant.parse("2026-12-06T23:55:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final List<List<String>> started = new ArrayList<>();

    private ReadingServiceRestart restart(String url, String python, int maxTries) {
        ReadingServiceRestart.Settings settings = new ReadingServiceRestart.Settings(python, folder.toString(),
                "reading_service.py --port 8785  --engine doctr", folder.resolve("logs/rs.log").toString(),
                folder.resolve("rs.pid").toString(), folder.resolve("rs-started").toString(), maxTries, 60);
        return new ReadingServiceRestart(settings, url, clock, (command, directory, log) -> {
            started.add(command);
            assertEquals(folder.toFile(), directory);
            return 4242L;
        });
    }

    @Test
    void atMostTheTriesPerOutage_atLeastTheGapApart_andAgainAfterItWasBack() throws IOException {
        ReadingServiceRestart restart = restart("http://127.0.0.1:8785", "py", 3);
        assertTrue(restart.enabled());
        restart.whileDown();
        assertEquals(1, started.size());
        assertEquals(List.of("py", "reading_service.py", "--port", "8785", "--engine", "doctr"), started.getFirst());
        assertEquals("4242", Files.readString(folder.resolve("rs.pid")), "the stop script's process number");
        assertEquals("4242", Files.readString(folder.resolve("rs-started")), "and its marker");

        now = now.plusSeconds(30);
        restart.whileDown();
        assertEquals(1, started.size(), "too soon");
        for (int i = 0; i < 5; i++) {
            now = now.plusSeconds(61);
            restart.whileDown();
        }
        assertEquals(3, started.size(), "never more than 3 tries in one outage");

        restart.back();
        now = now.plusSeconds(1);
        restart.whileDown();
        assertEquals(4, started.size(), "a new outage may try again");
    }

    @Test
    void neverForAServiceOnAnotherMachine_orWithoutAProgramSet() {
        ReadingServiceRestart remote = restart("http://10.1.2.3:8765", "py", 3);
        remote.whileDown();
        assertFalse(remote.enabled());
        assertEquals("off(not-this-machine)", remote.describe());
        ReadingServiceRestart unset = restart("http://localhost:8765", "", 3);
        unset.whileDown();
        assertEquals("off", unset.describe());
        ReadingServiceRestart none = restart("http://localhost:8765", "py", 0);
        none.whileDown();
        assertTrue(started.isEmpty());
        assertTrue(ReadingServiceRestart.onThisMachine("http://[::1]:8765"));
        assertFalse(ReadingServiceRestart.onThisMachine("not an address"));
    }

    @Test
    void aStartThatFails_usesATry_andNothingIsThrown() {
        ReadingServiceRestart.Settings settings = new ReadingServiceRestart.Settings("py", folder.toString(), "",
                "", "", "", 2, 60);
        ReadingServiceRestart failing = new ReadingServiceRestart(settings, "http://127.0.0.1:1", clock,
                (command, directory, log) -> {
                    throw new IOException("no such program");
                });
        failing.whileDown();
        assertEquals(1, failing.tries());
    }

    @Test
    void onWindowsThePythonWithoutAWindowIsUsedWhenItStandsBesideIt() throws IOException {
        Path bin = Files.createDirectories(folder.resolve("venv"));
        File python = Files.createFile(bin.resolve("python.exe")).toFile();
        assertEquals(python.getPath(), ReadingServiceRestart.windowless(python.getPath()), "no pythonw: as given");
        File pythonw = Files.createFile(bin.resolve("pythonw.exe")).toFile();
        assertEquals(pythonw.getPath(), ReadingServiceRestart.windowless(python.getPath()));
        assertEquals("python3", ReadingServiceRestart.windowless("python3"));
    }
}
