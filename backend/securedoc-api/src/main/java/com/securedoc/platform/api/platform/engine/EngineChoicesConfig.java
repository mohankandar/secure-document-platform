package com.securedoc.platform.api.platform.engine;

import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.application.settings.engine.CaseEngineChoices;
import com.securedoc.platform.application.settings.engine.InstallEngineChoices;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Task 0351 step 3: each case's engine choices (its start profile; a case from before 0351: the install's settings, read
 * once here as the first profile reads them).
 */
@Configuration
public class EngineChoicesConfig {

    @Bean
    public CaseEngineChoices caseEngineChoices(ObjectProvider<EngineProfiles> profiles, Environment environment) {
        return new CaseEngineChoices(profiles.getIfAvailable(), InstallEngineChoices.of(environment::getProperty));
    }
}
