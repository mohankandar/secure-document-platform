package com.securedoc.platform.application.export;

import com.securedoc.platform.domain.error.CodedStateException;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.util.Comparator;
import java.util.List;

/**
 * R27-C2 (owner 17 Dec 21:47, design chat 18 Dec 08:29): where an entity's finished cases go. Its own main destination
 * when it has one (a document store or its own folder), else the install's default (the install's export folder, when
 * the install has one). Fail closed: an entity whose main destination is switched off waits; it never falls back to
 * the install's folder, until IT retires it.
 */
public sealed interface MainDestination {

    /** The entity's own folder. */
    record EntityFolder(IntegrationConnection connection) implements MainDestination { }

    /** The entity's own document store. */
    record EntityStore(IntegrationConnection connection) implements MainDestination { }

    /** No main destination of its own: the install's export folder. */
    record InstallFolder() implements MainDestination { }

    /** Its main destination is switched off: nothing is sent until IT switches it on (LV-DLV-006, NEEDS_IT). */
    record SwitchedOff(IntegrationConnection connection) implements MainDestination { }

    /** No main destination of its own and the install has no folder (LV-DLV-006, NEEDS_IT). */
    record NotSetUp() implements MainDestination { }

    /**
     * @param entityConnections every connection of one entity
     * @param installFolder     whether the install has an export folder ({@code securedoc.delivery.type=local})
     */
    static MainDestination choose(List<IntegrationConnection> entityConnections, boolean installFolder) {
        // A retired one (design chat 18 Dec 08:45) is never used again: as if it were not there.
        List<IntegrationConnection> own = entityConnections.stream()
                .filter(c -> c.isMainDestination() && !c.isRetired()).toList();
        List<IntegrationConnection> on = own.stream().filter(IntegrationConnection::enabled).toList();
        if (on.size() > 1) {
            throw new CodedStateException(LvErrorCode.CFG_005, "The entity has more than one main destination switched on");
        }
        if (on.size() == 1) {
            IntegrationConnection c = on.get(0);
            return c.isMainDestinationFolder() ? new EntityFolder(c) : new EntityStore(c);
        }
        if (!own.isEmpty()) {
            return new SwitchedOff(own.stream().max(Comparator.comparing(IntegrationConnection::updatedAt)).orElseThrow());
        }
        return installFolder ? new InstallFolder() : new NotSetUp();
    }
}
