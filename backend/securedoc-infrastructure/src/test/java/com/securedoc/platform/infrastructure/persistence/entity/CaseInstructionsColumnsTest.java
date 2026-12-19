package com.securedoc.platform.infrastructure.persistence.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** For one release the setting is written to its column and to its earlier one alike, so the release before reads it. */
class CaseInstructionsColumnsTest {

    @Test
    void theSettingIsWrittenToBothColumnsAlike() {
        TenantRedactionPolicyEntity entity = new TenantRedactionPolicyEntity();
        entity.setCaseInstructionsEnabled(true);
        assertTrue(entity.isCaseInstructionsEnabled());
        assertTrue(entity.documentContextEnabled());
        entity.setCaseInstructionsEnabled(false);
        assertFalse(entity.isCaseInstructionsEnabled());
        assertFalse(entity.documentContextEnabled());
    }
}
