package com.securedoc.platform.api.platform.engine;

import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.application.settings.engine.EngineProfile;
import com.securedoc.platform.application.settings.engine.InstallEngineChoices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Task 0351: at start, the first engine profile is written from the install's settings when there is none yet (several
 * servers starting at once write one between them). Logged once, {@code ENGINE_PROFILE_CURRENT} (its id; model names and
 * fixed words, never a key). A case started before a profile exists has none and is processed with the install's
 * settings, which the first profile repeats.
 */
@Component
public class EngineProfileFirstStart {

    private static final Logger log = LoggerFactory.getLogger(EngineProfileFirstStart.class);

    private final ObjectProvider<EngineProfiles> profiles;
    private final Environment environment;

    public EngineProfileFirstStart(ObjectProvider<EngineProfiles> profiles, Environment environment) {
        this.profiles = profiles;
        this.environment = environment;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void writeFirstIfNone() {
        EngineProfiles store = profiles.getIfAvailable();
        if (store == null) return;
        try {
            EngineProfile current = store.firstIfNone(InstallEngineChoices.of(environment::getProperty));
            log.info("ENGINE_PROFILE_CURRENT profile={} createdBy={}", current.id(),
                    EngineProfile.FROM_INSTALL.equals(current.createdBy()) ? EngineProfile.FROM_INSTALL : "platform-operations");
        } catch (RuntimeException notWritten) {
            log.warn("ENGINE_PROFILE_NOT_WRITTEN type={}", notWritten.getClass().getSimpleName());
        }
    }
}
