package com.securedoc.platform.api.storage;

import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Task 0125: a server that stops cleanly removes its own row; a database that is already gone does not stop the stop. */
class ProcessingStorageNodeMonitorLeaveTest {

    @Test
    void aCleanStopRemovesThisServersOwnRow() {
        ProcessingStorageConfigurationRepository repository = mock(ProcessingStorageConfigurationRepository.class);
        ProcessingStorageNodeMonitor monitor = new ProcessingStorageNodeMonitor(repository, null, "APP-01");
        monitor.leave();
        verify(repository).removeNode("APP-01", monitor.processInstanceId());
    }

    @Test
    void aFailedRemovalIsOnlyLogged() {
        ProcessingStorageConfigurationRepository repository = mock(ProcessingStorageConfigurationRepository.class);
        ProcessingStorageNodeMonitor monitor = new ProcessingStorageNodeMonitor(repository, null, "APP-01");
        doThrow(new IllegalStateException("database closed")).when(repository).removeNode("APP-01", monitor.processInstanceId());
        monitor.leave();
    }
}
