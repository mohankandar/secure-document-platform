package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.Optional;

/**
 * R27-C2 (design chat 18 Dec 08:29): where an entity's own main-destination folder may be; LV-339: a split folder too.
 * Checked on save, on enable and before every use. A refusal is a short reason; it never repeats the path.
 */
@FunctionalInterface
public interface MainDestinationFolderRule {

    /** Refuses every folder: an install that has not set up the rule lets no entity choose a folder. */
    MainDestinationFolderRule REFUSE_ALL = (tenantId, connectionId, path) ->
            Optional.of("an entity's own folder is not set up on this install");

    /** Why this folder may not be the entity's main destination, or empty when it may. */
    Optional<String> refusal(TenantId tenantId, IntegrationConnectionId connectionId, String path);
}
