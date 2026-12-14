package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.roles.AssistantConfig;
import com.securedoc.platform.api.config.roles.ManagerConfig;
import com.securedoc.platform.application.settings.engine.CaseEngineChoices;
import com.securedoc.platform.application.settings.engine.EngineChoice;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0351 step 3: the manager's re-read and Docling follow each case's engine choices. */
class Task0351EngineChoicesWiringTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final DocumentId DOCUMENT = DocumentId.generate();
    private static final PackageId CASE = PackageId.generate();

    @Test
    void theManagersReReadIsOffOnlyWhereTheCaseSaysOffUnderALicenceForTests() {
        AtomicBoolean testLicence = new AtomicBoolean(true);
        var off = new CaseEngineChoices(null, Map.of(EngineChoice.MANAGER_REREAD, EngineChoice.OFF));
        var full = new CaseEngineChoices(null, Map.of(EngineChoice.MANAGER_REREAD, EngineChoice.FULL_READ));
        assertTrue(ManagerConfig.managerRereadOff(off, (t, d) -> CASE, testLicence::get).test(TENANT, DOCUMENT));
        assertFalse(ManagerConfig.managerRereadOff(full, (t, d) -> CASE, testLicence::get).test(TENANT, DOCUMENT));
        assertFalse(ManagerConfig.managerRereadOff(off, (t, d) -> null, testLicence::get).test(TENANT, DOCUMENT),
                "a document whose case is not found: read");
        testLicence.set(false);
        assertFalse(ManagerConfig.managerRereadOff(off, (t, d) -> CASE, testLicence::get).test(TENANT, DOCUMENT),
                "any other licence: read, whatever the profile says");
    }

    @Test
    void theRegionsServiceIsMadeWhereverItHasAnAddress() {
        assertNotNull(AssistantConfig.pageRegionsForProfiles("reader-lines", "http://127.0.0.1:8765"),
                "a profile may turn Docling on");
        assertNotNull(AssistantConfig.pageRegionsForProfiles("docling", "http://127.0.0.1:8765"));
        assertNull(AssistantConfig.pageRegionsForProfiles("reader-lines", " "));
        assertThrows(IllegalStateException.class, () -> AssistantConfig.pageRegionsForProfiles("docling", ""));
        assertThrows(IllegalStateException.class, () -> AssistantConfig.pageRegionsForProfiles("layout", "http://x"));
    }
}
