package com.securedoc.platform.domain.finding;

import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Task 0317: a finding of a data-only kind of the kinds list is CUSTOM carrying the kind's key; nothing else is. */
class Task0317FindingKindKeyTest {

    private static Finding of(EntityType type) {
        return Finding.create(TenantId.of(UUID.randomUUID()), DocumentId.of(UUID.randomUUID()), type,
                FindingLocation.textOnly(1, 0, 5), Confidence.of(0.9), DetectorSource.of("kinds-list-pattern", "1"),
                FindingOrigin.of(DetectionPath.TEXT, List.of()));
    }

    @Test
    void aCustomFindingCarriesItsKindsKey() {
        Finding f = of(EntityType.CUSTOM);
        assertEquals("CUSTOM", f.kind());
        f.applyKindKey("MEDICAL_RECORD_NUMBER");
        assertEquals("MEDICAL_RECORD_NUMBER", f.kind());
        assertEquals(EntityType.CUSTOM, f.entityType());
    }

    @Test
    void aBuiltInKindKeepsItsName() {
        Finding f = of(EntityType.SSN);
        assertEquals("SSN", f.kind());
        assertThrows(IllegalStateException.class, () -> f.applyKindKey("MEDICAL_RECORD_NUMBER"));
    }

    @Test
    void aKeyOfTheWrongFormOrABuiltInNameIsRefused() {
        Finding f = of(EntityType.CUSTOM);
        assertThrows(IllegalArgumentException.class, () -> f.applyKindKey("medical"));
        assertThrows(IllegalArgumentException.class, () -> f.applyKindKey(null));
        assertThrows(IllegalArgumentException.class, () -> f.applyKindKey("A" + "B".repeat(60)));
        assertThrows(IllegalArgumentException.class, () -> f.applyKindKey("SSN"));
        assertEquals("CUSTOM", f.kind());
    }
}
