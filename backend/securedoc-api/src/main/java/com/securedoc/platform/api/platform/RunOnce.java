package com.securedoc.platform.api.platform;

import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Task 0273: a maintenance job (retention purge, empty-case expiry, external-intake expiry) runs on one server at a
 * time. Each run takes a PostgreSQL session lock named {@code lexavault.run-once:<job>} on a connection of its own
 * and gives it back when the run ends; a server that stops loses its connection and so its lock. A server that finds
 * the lock taken skips this round (the other server is doing the work; the next round finds nothing left twice).
 * Switch {@code securedoc.cluster.run-once} (default on); off, every server runs every job as before. Fails closed: when
 * the lock cannot be asked for, the round is skipped and logged.
 */
@Component
public class RunOnce {
    private static final Logger log = LoggerFactory.getLogger(RunOnce.class);
    static final String LOCK = "SELECT pg_try_advisory_lock(hashtextextended(?, 0))";
    static final String UNLOCK = "SELECT pg_advisory_unlock(hashtextextended(?, 0))";

    private final DataSource dataSource;
    private final boolean on;

    @Autowired
    public RunOnce(DataSource dataSource, @Value("${securedoc.cluster.run-once:true}") boolean on) {
        this.dataSource = dataSource;
        this.on = on;
    }

    /** Every server runs every job (the switch off; also for tests that build a job by hand). */
    public static RunOnce everyServer() {
        return new RunOnce(null, false);
    }

    public boolean on() {
        return on;
    }

    /** Runs the job here unless another server is running it now. True when it ran here. */
    public boolean run(String job, Runnable work) {
        if (!on) {
            work.run();
            return true;
        }
        String name = "lexavault.run-once:" + job;
        Connection connection;
        try {
            connection = dataSource.getConnection();
        } catch (Exception e) {
            log.warn("RUN_ONCE_SKIPPED job={} reasonCode=LOCK_UNAVAILABLE type={}", job, e.getClass().getSimpleName());
            return false;
        }
        try (connection) {
            if (!ask(connection, LOCK, name)) {
                log.debug("RUN_ONCE_SKIPPED job={} reasonCode=RUNNING_ELSEWHERE", job);
                return false;
            }
            try {
                work.run();
                return true;
            } finally {
                try {
                    ask(connection, UNLOCK, name);
                } catch (Exception e) {
                    // A pooled connection keeps its session when given back: take it out of the pool, which ends the
                    // session and with it the lock.
                    log.warn("RUN_ONCE_UNLOCK_FAILED job={} type={}", job, e.getClass().getSimpleName());
                    evict(connection);
                }
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.warn("RUN_ONCE_SKIPPED job={} reasonCode=LOCK_UNAVAILABLE type={}", job, e.getClass().getSimpleName());
            return false;
        }
    }

    private void evict(Connection connection) {
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) dataSource.unwrap(HikariDataSource.class).evictConnection(connection);
            else connection.abort(Runnable::run);
        } catch (Exception ignored) {
            // Nothing more to do: the database ends the session when the connection goes.
        }
    }

    private static boolean ask(Connection connection, String sql, String name) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }
}
