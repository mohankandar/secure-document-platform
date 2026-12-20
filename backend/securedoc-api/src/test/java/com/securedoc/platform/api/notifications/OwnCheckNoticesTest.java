package com.securedoc.platform.api.notifications;

import com.documentplatform.monitoring.CheckResult;
import com.documentplatform.monitoring.CheckState;
import com.documentplatform.monitoring.DependencyCheck;
import com.documentplatform.monitoring.DependencyStatus;
import com.documentplatform.monitoring.MonitoringCode;
import com.documentplatform.monitoring.Verdict;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Task 0060: the key service and the erase log among this server's own checks; each server tells and clears its own. */
class OwnCheckNoticesTest {
    private static List<String> told(String check, CheckState state) {
        DependencyCheck named = mock(DependencyCheck.class);
        when(named.name()).thenReturn(check);
        when(named.group()).thenReturn("services");
        CheckResult result = CheckResult.of(named, state == CheckState.WORKING ? Verdict.working()
                : state == CheckState.DOWN ? Verdict.down(MonitoringCode.MON_KEY_SERVICE_DOWN, Map.of("keyService", "test"))
                : Verdict.problems(MonitoringCode.MON_KEY_SERVICE_DOWN, Map.of("keyService", "test")),
                java.time.Instant.now(), java.time.Duration.ZERO);
        DependencyStatus status = mock(DependencyStatus.class);
        when(status.results()).thenReturn(List.of(result));
        return notices(status).ownChecks(TenantId.generate()).stream()
                .map(e -> e.type().value() + "|" + e.identifier().value()).toList();
    }

    private static StoredNotices notices(DependencyStatus status) {
        var beans = new StaticListableBeanFactory(Map.of("status", status));
        return new StoredNotices(mock(org.springframework.jdbc.core.JdbcTemplate.class), null,
                beans.getBeanProvider(DependencyStatus.class),
                beans.getBeanProvider(com.securedoc.platform.application.intake.IntakeGate.class),
                mock(PlatformTransactionManager.class), "server-1");
    }

    @Test
    void aCheckThatIsNotWorkingIsToldByItsServer() {
        for (CheckState bad : List.of(CheckState.DOWN, CheckState.HAVING_PROBLEMS)) {
            assertEquals(List.of("system.key-service-down|server-1"), told("key-service", bad));
            assertEquals(List.of("system.erase-log-stop|server-1"), told("erase-log", bad));
        }
        assertEquals(List.of(), told("key-service", CheckState.WORKING));
        // The check's real name, so a model server that is down is told (it never was before this task).
        assertEquals(List.of("system.ai-model-down|server-1"), told("service-model-server", CheckState.DOWN));
        StoredNotices notices = notices(mock(DependencyStatus.class));
        for (var type : List.of(LexaVaultEvents.KEY_SERVICE_DOWN, LexaVaultEvents.ERASE_LOG_STOP)) {
            assertTrue(notices.mine(type, com.documentplatform.notifications.RecordIdentifier.of("server-1")));
            assertFalse(notices.mine(type, com.documentplatform.notifications.RecordIdentifier.of("server-2")));
            assertTrue(LexaVaultEvents.OPERATIONAL.contains(type));
        }
    }

    /**
     * Task 0345: a stage with work waiting and nobody taking it (or a worker of it dead) is told by the server that sees
     * it: critical, at once (the check has waited its own minutes), again every 4 hours, and Recovered when it ends.
     */
    @Test
    void aStageNotTakingWorkIsToldAtOnceAndEndsWithRecovered() {
        assertEquals(List.of("system.stage-not-taking-work|server-1"), told("stage-work", CheckState.DOWN));
        assertEquals(List.of(), told("stage-work", CheckState.WORKING));
        StoredNotices notices = notices(mock(DependencyStatus.class));
        assertTrue(notices.mine(LexaVaultEvents.STAGE_NOT_TAKING_WORK,
                com.documentplatform.notifications.RecordIdentifier.of("server-1")));
        assertFalse(notices.mine(LexaVaultEvents.STAGE_NOT_TAKING_WORK,
                com.documentplatform.notifications.RecordIdentifier.of("server-2")), "each server clears its own");
        assertTrue(LexaVaultEvents.OPERATIONAL.contains(LexaVaultEvents.STAGE_NOT_TAKING_WORK), "raised and Recovered");
        var type = LexaVaultEvents.catalogue().require(LexaVaultEvents.STAGE_NOT_TAKING_WORK);
        assertTrue(type.critical(), "can't be switched off");
        assertTrue(type.continuous());
        assertEquals("Work waiting, nobody taking it", type.name());
        assertEquals(0, type.defaults().conditionTiming().alertAfter().toMinutes());
    }

    /** Stored files missing are told by the server whose comparison found them, at once, and Recovered when none are. */
    @Test
    void storedFilesMissingAreToldAtOnceByTheServerThatFoundThem() {
        assertEquals(List.of("system.stored-files-missing|server-1"), told("stored-files", CheckState.HAVING_PROBLEMS));
        assertEquals(List.of(), told("stored-files", CheckState.WORKING));
        StoredNotices notices = notices(mock(DependencyStatus.class));
        assertFalse(notices.mine(LexaVaultEvents.STORED_FILES_MISSING,
                com.documentplatform.notifications.RecordIdentifier.of("server-2")), "each server clears its own");
        assertTrue(LexaVaultEvents.OPERATIONAL.contains(LexaVaultEvents.STORED_FILES_MISSING), "raised and Recovered");
        var type = LexaVaultEvents.catalogue().require(LexaVaultEvents.STORED_FILES_MISSING);
        assertTrue(type.critical(), "can't be switched off");
        assertEquals("Stored files missing", type.name());
        assertEquals(0, type.defaults().conditionTiming().alertAfter().toMinutes());
    }

    /**
     * Task 0263 (owner 6 Dec 18:14): the Python reader down is told by the server that sees it, like the AI model down:
     * critical, after 2 minutes, again every 4 hours, and once when it ends.
     */
    @Test
    void aReadingServiceDownIsToldAfterTwoMinutesAndEndsWithRecovered() {
        assertEquals(List.of("system.reading-service-down|server-1"), told("service-reading", CheckState.DOWN));
        assertEquals(List.of(), told("service-reading", CheckState.WORKING));
        StoredNotices notices = notices(mock(DependencyStatus.class));
        assertFalse(notices.mine(LexaVaultEvents.READING_SERVICE_DOWN,
                com.documentplatform.notifications.RecordIdentifier.of("server-2")), "each server clears its own");
        assertTrue(LexaVaultEvents.OPERATIONAL.contains(LexaVaultEvents.READING_SERVICE_DOWN), "raised and Recovered");
        var type = LexaVaultEvents.catalogue().require(LexaVaultEvents.READING_SERVICE_DOWN);
        assertTrue(type.critical(), "can't be switched off");
        assertTrue(type.continuous());
        assertEquals("Python reader down", type.name());
        assertEquals(2, type.defaults().conditionTiming().alertAfter().toMinutes());
        assertEquals(240, type.defaults().conditionTiming().repeatEvery().toMinutes());
    }
}
