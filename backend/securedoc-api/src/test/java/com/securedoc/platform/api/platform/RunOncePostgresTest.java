package com.securedoc.platform.api.platform;

import com.securedoc.platform.api.testsupport.TestDatabasePool;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0273: two servers on one database (two connection pools). While one runs a job the other skips it; when the
 * first is done, or its server stops mid-run (its database session ends), the other runs it. A database of its own,
 * dropped afterwards.
 */
@EnabledIfEnvironmentVariable(named = "LEXAVAULT_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class RunOncePostgresTest {
    private static String adminUrl;
    private static String user;
    private static String password;
    private static String dbName;
    private static HikariDataSource serverA;
    private static HikariDataSource serverB;

    @BeforeAll
    static void start() throws Exception {
        adminUrl = System.getenv("LEXAVAULT_TEST_PG_URL");
        user = System.getenv("LEXAVAULT_TEST_PG_USER");
        password = System.getenv("LEXAVAULT_TEST_PG_PASSWORD");
        dbName = "lv_t_run_once_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
            s.execute("CREATE DATABASE " + dbName);
        }
        String url = adminUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + dbName + "$1");
        serverA = TestDatabasePool.of(url, user, password);
        serverB = TestDatabasePool.of(url, user, password);
    }

    @AfterAll
    static void stop() throws Exception {
        if (serverA != null) serverA.close();
        if (serverB != null) serverB.close();
        if (dbName != null) {
            try (Connection admin = DriverManager.getConnection(adminUrl, user, password); Statement s = admin.createStatement()) {
                s.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
            }
        }
    }

    @Test
    void whileOneServerRunsAJobTheOtherSkipsItAndRunsItAfterwards() throws Exception {
        RunOnce a = new RunOnce(serverA, true);
        RunOnce b = new RunOnce(serverB, true);
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        CompletableFuture<Boolean> first = CompletableFuture.supplyAsync(() -> a.run("retention-purge", () -> {
            running.countDown();
            await(finish);
        }));
        assertTrue(running.await(20, TimeUnit.SECONDS));

        assertFalse(b.run("retention-purge", () -> { }), "the other server skips the job while it runs");
        assertTrue(b.run("empty-case-expiry", () -> { }), "another job is not held up");

        finish.countDown();
        assertTrue(first.get(20, TimeUnit.SECONDS));
        assertTrue(b.run("retention-purge", () -> { }), "once the first is done, the next round runs anywhere");
    }

    @Test
    void whenTheServerRunningAJobStopsTheOtherTakesItAtItsNextRound() throws Exception {
        RunOnce a = new RunOnce(serverA, true);
        RunOnce b = new RunOnce(serverB, true);
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        CompletableFuture<Boolean> stopped = CompletableFuture.supplyAsync(() -> a.run("external-intake-expiry", () -> {
            running.countDown();
            await(never);
        }));
        assertTrue(running.await(20, TimeUnit.SECONDS));
        assertFalse(b.run("external-intake-expiry", () -> { }));

        // The first server goes away: its database session ends, and with it its lock.
        try (Connection admin = serverB.getConnection(); Statement s = admin.createStatement();
             ResultSet r = s.executeQuery("SELECT pg_terminate_backend(pid) FROM pg_locks WHERE locktype = 'advisory'"
                     + " AND granted AND pid <> pg_backend_pid()"
                     + " AND database = (SELECT oid FROM pg_database WHERE datname = current_database())")) {
            assertTrue(r.next() && r.getBoolean(1));
        }

        // pg_terminate_backend only signals the session: its lock goes when that backend has exited, a moment later
        // (CI run 49210030140 tried once, too soon). The other server takes the job at one of its next rounds.
        boolean took = false;
        for (long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20); !took && System.nanoTime() < until; ) {
            took = b.run("external-intake-expiry", () -> { });
            if (!took) Thread.sleep(100);
        }
        assertTrue(took);
        never.countDown();
        stopped.handle((ran, failure) -> null).get(20, TimeUnit.SECONDS);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) throw new IllegalStateException("not released");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
