package com.securedoc.platform.api.platform;

import com.securedoc.platform.api.dto.WatchedFolderScanResponse;

import java.time.Instant;

/**
 * Task 0274: one of the caller's entity's own watched folders. {@code refusal} is why its path is not read (never the
 * path); {@code role} is this server's part (ACTIVE, STANDBY, ACTIVE_SINGLE_NODE, COORDINATION_DEGRADED).
 */
public record EntityWatchedFolderStatus(String connectionId, String folderKey, boolean perEntitySwitchOn, boolean enabled,
                                        boolean folderSet, String refusal, String role, Instant lastRunAt,
                                        String lastOutcome, WatchedFolderScanResponse lastResult) {
}
