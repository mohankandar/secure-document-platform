package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.settings.engine.EngineChoice;
import com.securedoc.platform.application.settings.engine.EngineProfile;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Task 0351: the engine profiles ({@code engine_profiles}, changelog 126), written once and never changed, and the
 * profile each case started with ({@code document_packages.engine_profile_id}).
 */
public interface EngineProfiles {

    /** The newest profile; empty before the first one is written. */
    Optional<EngineProfile> current();

    /** The profile with this id. */
    Optional<EngineProfile> byId(UUID id);

    /**
     * Writes a new profile, which becomes the current one, only while {@code expectedCurrent} is still the current one
     * (two people saving at once: the second is refused, nothing is written).
     *
     * @throws StaleProfile when another profile was written meanwhile
     */
    EngineProfile add(Map<EngineChoice, String> choices, String createdBy, UUID expectedCurrent);

    /**
     * Writes the first profile when there is none yet (several servers starting at once write one between them), and
     * returns the current one.
     */
    EngineProfile firstIfNone(Map<EngineChoice, String> choices);

    /**
     * Gives the case the current profile, only when it has none yet: a case keeps the profile it started with, also
     * when it is processed again. Nothing happens while no profile exists.
     */
    void stampCase(TenantId tenantId, PackageId packageId);

    /** The profile the case started with; empty for a case started before task 0351. */
    Optional<EngineProfile> ofCase(TenantId tenantId, PackageId packageId);

    /** Another profile was written after the one a change was based on. */
    final class StaleProfile extends RuntimeException {
        public StaleProfile() {
            super("Another engine profile was saved meanwhile");
        }
    }
}
