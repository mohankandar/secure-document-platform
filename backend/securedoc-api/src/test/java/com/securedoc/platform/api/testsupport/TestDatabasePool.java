package com.securedoc.platform.api.testsupport;

import com.zaxxer.hikari.HikariDataSource;

/**
 * Task 0127: a small connection pool for a PostgreSQL test class's own database. A {@code DriverManagerDataSource}
 * opens a new connection for every query and closes it straight after; each close leaves the port in TIME_WAIT for
 * minutes, and a heavy class (StagedPipelinePostgresTest) used up the machine's local ports, so two sessions running
 * such classes at once failed each other with "address already in use". A pool reuses a handful of connections.
 *
 * <p>Pooling carries no state from one use to the next here: the product takes transaction-scoped advisory locks
 * ({@code pg_advisory_xact_lock}), and (task 0273, {@code RunOnce}) session locks it gives back before the connection
 * goes back to the pool (or takes the connection out of the pool when it cannot), and sets no session settings. Close it (a Spring context closes a bean of this type
 * itself) before dropping the database.
 */
public final class TestDatabasePool {
    /** Enough for the most parallel test (several stage workers, each with a nested transaction) plus the test itself. */
    static final int MAX_CONNECTIONS = 20;

    private TestDatabasePool() {
    }

    public static HikariDataSource of(String url, String user, String password) {
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(url);
        pool.setUsername(user);
        pool.setPassword(password);
        pool.setMaximumPoolSize(MAX_CONNECTIONS);
        pool.setMinimumIdle(0);
        pool.setPoolName("test-" + url.substring(url.lastIndexOf('/') + 1));
        return pool;
    }
}
