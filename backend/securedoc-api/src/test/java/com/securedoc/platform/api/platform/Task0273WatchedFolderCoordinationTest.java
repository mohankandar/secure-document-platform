package com.securedoc.platform.api.platform;

import com.securedoc.platform.application.intake.watched.WatchedFolderIntakeService;
import com.securedoc.platform.application.port.out.WatchedFolderLeasePort;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.infrastructure.intake.WatchedFolderProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Task 0273: watched-folder coordination is on by default, so of several servers only the one holding the lease scans;
 * off, a server scans on its own as before. Both positions.
 */
class Task0273WatchedFolderCoordinationTest {
    private final WatchedFolderIntakeService intake = mock(WatchedFolderIntakeService.class);
    private final WatchedFolderProperties folder = new WatchedFolderProperties();
    private final PlatformAdminProperties admin = new PlatformAdminProperties();
    private final WatchedFolderLeasePort leases = mock(WatchedFolderLeasePort.class);
    private final WatchedFolderScheduler scheduler = new WatchedFolderScheduler(intake, folder, admin,
            new AuditService(r -> { }), leases);

    @BeforeEach
    void setUp() {
        when(intake.gate()).thenReturn(com.securedoc.platform.application.intake.IntakeGate.OPEN);
        // A scan that is reached fails at once: the test only asks whether this server scanned, and with which lease.
        when(intake.scan(any(), any(), any())).thenThrow(new IllegalStateException("reached"));
        folder.setEnabled(true);
        admin.setWatchedFolderSchedulingEnabled(true);
        admin.setWatchedFolderTenantId(UUID.randomUUID().toString());
        admin.setWatchedFolderActorId(UUID.randomUUID().toString());
        admin.setWatchedFolderNodeId("host-8081");
    }

    @Test
    void coordinationIsOnByDefault() {
        assertTrue(new PlatformAdminProperties().isWatchedFolderCoordinationEnabled());
    }

    @Test
    void onAServerWhoseLeaseIsHeldByAnotherWaitsAndDoesNotScan() {
        when(leases.acquireOrRenew(eq("watched-folder-intake"), anyString(), any())).thenReturn(Optional.empty());

        scheduler.scheduledScan();

        verify(intake, never()).scan(any(), any(), any());
        assertEquals("STANDBY", scheduler.status().scannerRole());
    }

    @Test
    void onTheServerHoldingTheLeaseScansWithItsFencingToken() {
        Instant now = Instant.now();
        when(leases.acquireOrRenew(eq("watched-folder-intake"), argThat(o -> o.startsWith("host-8081/")), any()))
                .thenAnswer(a -> Optional.of(new WatchedFolderLeasePort.LeaseSnapshot("watched-folder-intake",
                        a.getArgument(1), 7, now, now, now.plusSeconds(30))));

        scheduler.scheduledScan();

        verify(intake).scan(any(), any(), argThat(lease -> lease.fencingToken() == 7));
        assertEquals("ACTIVE", scheduler.status().scannerRole());
    }

    @Test
    void offAServerScansOnItsOwnWithoutALease() {
        admin.setWatchedFolderCoordinationEnabled(false);

        scheduler.scheduledScan();

        verify(intake).scan(any(), any(), argThat(lease -> lease.fencingToken() == 0));
        verifyNoInteractions(leases);
        assertEquals("ACTIVE_SINGLE_NODE", scheduler.status().scannerRole());
    }
}
