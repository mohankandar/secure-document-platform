package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;

import java.util.Optional;

/**
 * Task 0274: may this entity's watched folder be at this path? Checked when the connection is saved and again before
 * every scan. A refusal is a short reason the screen shows; it never repeats the path.
 */
public interface WatchedFolderPathRule {

    /** Refuses every path: an entity's own folder is not set up on this install. */
    WatchedFolderPathRule REFUSE_ALL = (tenant, connection, path) ->
            Optional.of("an entity's own watched folder is not set up on this install");

    Optional<String> refusal(TenantId tenantId, IntegrationConnectionId connectionId, String path);
}
