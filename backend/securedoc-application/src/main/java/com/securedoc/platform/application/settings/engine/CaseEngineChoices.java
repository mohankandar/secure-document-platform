package com.securedoc.platform.application.settings.engine;

import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Task 0351 (design note, step 3): the engine choice a case runs with. The profile the case started with; a case that
 * started before 0351 (no profile on it) or with no profiles wired: the install's settings, as it ran then. When the
 * case's profile cannot be read, the choice's default, which is the safe one for every choice (manager: full read;
 * Docling and the clerk: off, their items stay with a person); logged with the failure's type only.
 */
public final class CaseEngineChoices {

    private static final Logger log = LoggerFactory.getLogger(CaseEngineChoices.class);

    private final EngineProfiles profiles;
    private final Map<EngineChoice, String> install;

    /** {@code profiles} may be null (none wired: the install's settings decide); {@code install} as {@link InstallEngineChoices#of}. */
    public CaseEngineChoices(EngineProfiles profiles, Map<EngineChoice, String> install) {
        this.profiles = profiles;
        this.install = new EnumMap<>(EngineChoice.class);
        this.install.putAll(Objects.requireNonNull(install));
    }

    /** The case's value for {@code choice}; never null. A null case (not known): the choice's default. */
    public String value(TenantId tenantId, PackageId packageId, EngineChoice choice) {
        Objects.requireNonNull(choice);
        if (tenantId == null || packageId == null) return choice.defaultValue();
        Optional<EngineProfile> profile;
        try {
            profile = profiles == null ? Optional.empty() : profiles.ofCase(tenantId, packageId);
        } catch (RuntimeException failure) {
            log.warn("CASE_ENGINE_CHOICE_NOT_READ choice={} package={} type={}", choice.key(), packageId,
                    failure.getClass().getSimpleName());
            return choice.defaultValue();
        }
        if (profile.isPresent()) return profile.get().value(choice);
        String fromInstall = install.get(choice);
        return fromInstall == null || fromInstall.isEmpty() ? choice.defaultValue() : fromInstall;
    }

    /** Whether the case's {@code choice} is on. */
    public boolean on(TenantId tenantId, PackageId packageId, EngineChoice choice) {
        return EngineChoice.ON.equals(value(tenantId, packageId, choice));
    }
}
