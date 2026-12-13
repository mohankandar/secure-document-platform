package com.securedoc.platform.application.settings.engine;

import com.securedoc.platform.application.port.out.EngineProfiles;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0351 step 3: a case runs with its start profile; before 0351 with the install's settings; unreadable: the safe default. */
class CaseEngineChoicesTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final PackageId CASE = PackageId.generate();

    private static EngineProfiles answering(Optional<EngineProfile> ofCase, RuntimeException failure) {
        EngineSettingsServiceTest.Memory memory = new EngineSettingsServiceTest.Memory() {
            @Override
            public Optional<EngineProfile> ofCase(TenantId tenantId, PackageId packageId) {
                if (failure != null) throw failure;
                return ofCase;
            }
        };
        return memory;
    }

    private static Map<EngineChoice, String> install(String clerk, String manager) {
        Map<EngineChoice, String> m = new EnumMap<>(EngineChoice.class);
        m.put(EngineChoice.CLERK, clerk);
        m.put(EngineChoice.MANAGER_REREAD, manager);
        m.put(EngineChoice.DOCLING, EngineChoice.ON);
        return m;
    }

    @Test
    void theCasesStartProfileDecides() {
        Map<EngineChoice, String> saved = new EnumMap<>(EngineChoice.class);
        saved.put(EngineChoice.CLERK, EngineChoice.ON);
        saved.put(EngineChoice.MANAGER_REREAD, EngineChoice.OFF);
        var choices = new CaseEngineChoices(answering(Optional.of(new EngineProfile(UUID.randomUUID(), saved,
                Instant.now(), "a")), null), install(EngineChoice.OFF, EngineChoice.FULL_READ));
        assertTrue(choices.on(TENANT, CASE, EngineChoice.CLERK));
        assertEquals(EngineChoice.OFF, choices.value(TENANT, CASE, EngineChoice.MANAGER_REREAD));
        assertFalse(choices.on(TENANT, CASE, EngineChoice.DOCLING), "not in the profile: its default, not the install's");
    }

    @Test
    void aCaseFromBefore0351RunsWithTheInstallsSettings() {
        var choices = new CaseEngineChoices(answering(Optional.empty(), null), install(EngineChoice.ON, EngineChoice.OFF));
        assertTrue(choices.on(TENANT, CASE, EngineChoice.CLERK));
        assertEquals(EngineChoice.OFF, choices.value(TENANT, CASE, EngineChoice.MANAGER_REREAD));
        var unwired = new CaseEngineChoices(null, install(EngineChoice.ON, EngineChoice.OFF));
        assertTrue(unwired.on(TENANT, CASE, EngineChoice.DOCLING));
    }

    @Test
    void aProfileThatCannotBeReadOrAnUnknownCaseGivesTheSafeDefault() {
        var choices = new CaseEngineChoices(answering(Optional.empty(), new IllegalStateException("db")),
                install(EngineChoice.ON, EngineChoice.OFF));
        assertFalse(choices.on(TENANT, CASE, EngineChoice.CLERK), "clerk off: items stay with a person");
        assertFalse(choices.on(TENANT, CASE, EngineChoice.DOCLING));
        assertEquals(EngineChoice.FULL_READ, choices.value(TENANT, CASE, EngineChoice.MANAGER_REREAD), "the full read");
        var fine = new CaseEngineChoices(answering(Optional.empty(), null), install(EngineChoice.ON, EngineChoice.OFF));
        assertEquals(EngineChoice.FULL_READ, fine.value(TENANT, null, EngineChoice.MANAGER_REREAD));
    }
}
