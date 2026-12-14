package com.securedoc.platform.api.platform;

import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Task 0273: a maintenance job runs on one server at a time; the switch in both positions. */
class RunOnceTest {
    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final PreparedStatement lock = mock(PreparedStatement.class);
    private final PreparedStatement unlock = mock(PreparedStatement.class);
    private final AtomicInteger ran = new AtomicInteger();

    private void lockAnswers(boolean free) throws SQLException {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(RunOnce.LOCK)).thenReturn(lock);
        when(connection.prepareStatement(RunOnce.UNLOCK)).thenReturn(unlock);
        ResultSet locked = mock(ResultSet.class);
        when(locked.next()).thenReturn(true);
        when(locked.getBoolean(1)).thenReturn(free);
        when(lock.executeQuery()).thenReturn(locked);
        ResultSet unlocked = mock(ResultSet.class);
        when(unlocked.next()).thenReturn(true);
        when(unlocked.getBoolean(1)).thenReturn(true);
        when(unlock.executeQuery()).thenReturn(unlocked);
    }

    @Test
    void offEveryServerRunsTheJob() {
        RunOnce off = new RunOnce(dataSource, false);
        assertTrue(off.run("retention-purge", ran::incrementAndGet));
        assertTrue(RunOnce.everyServer().run("retention-purge", ran::incrementAndGet));
        assertEquals(2, ran.get());
        org.mockito.Mockito.verifyNoInteractions(dataSource);
    }

    @Test
    void onTheJobRunsWhenItsLockIsFreeAndTheLockIsGivenBack() throws SQLException {
        lockAnswers(true);
        assertTrue(new RunOnce(dataSource, true).run("retention-purge", ran::incrementAndGet));
        assertEquals(1, ran.get());
        verify(lock).setString(1, "lexavault.run-once:retention-purge");
        verify(unlock).setString(1, "lexavault.run-once:retention-purge");
        verify(connection).close();
    }

    @Test
    void onTheJobIsSkippedWhileAnotherServerRunsIt() throws SQLException {
        lockAnswers(false);
        assertFalse(new RunOnce(dataSource, true).run("retention-purge", ran::incrementAndGet));
        assertEquals(0, ran.get());
        verify(unlock, never()).executeQuery();
        verify(connection).close();
    }

    @Test
    void onWithoutTheDatabaseTheRoundIsSkipped() throws SQLException {
        when(dataSource.getConnection()).thenThrow(new SQLException("down"));
        assertFalse(new RunOnce(dataSource, true).run("retention-purge", ran::incrementAndGet));
        assertEquals(0, ran.get());
    }

    @Test
    void aFailingJobStillGivesItsLockBack() throws SQLException {
        lockAnswers(true);
        assertThrows(IllegalStateException.class, () -> new RunOnce(dataSource, true).run("retention-purge", () -> {
            throw new IllegalStateException("job");
        }));
        verify(unlock).executeQuery();
        verify(connection).close();
    }

    @Test
    void aLockThatCannotBeGivenBackTakesItsConnectionOutOfThePool() throws SQLException {
        lockAnswers(true);
        when(unlock.executeQuery()).thenThrow(new SQLException("gone"));
        assertTrue(new RunOnce(dataSource, true).run("retention-purge", ran::incrementAndGet));
        verify(connection).abort(any());
    }
}
