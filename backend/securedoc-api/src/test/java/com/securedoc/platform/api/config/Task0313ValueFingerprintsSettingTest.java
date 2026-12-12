package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.roles.CaseMemoryConfig;
import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.fingerprint.Fingerprinter;
import com.documentplatform.crypto.testkit.InMemoryKeyService;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0313 (a): findings carry a value fingerprint only with keys (a customer install). Without keys (a local
 * development start) there are none, and the business holds are let go within their document. Synthetic digits only.
 */
class Task0313ValueFingerprintsSettingTest {

    private final InMemoryKeyService keys = new InMemoryKeyService();
    private final CustomerId customer = CustomerId.fromTenantId("TEN-TEST-0313");
    private final TenantId tenant = TenantId.of(UUID.randomUUID());

    @Test
    void withoutKeysThereAreNoFingerprints() {
        assertNull(CaseMemoryConfig.valueFingerprints(null));
        assertNull(CaseMemoryConfig.valueFingerprints(parts(null)));
    }

    @Test
    void withKeysTheSameDigitsGiveTheSameKeyedFingerprintPerEntity() {
        keys.createKeys(customer);
        var fingerprints = CaseMemoryConfig.valueFingerprints(parts(new Fingerprinter(keys)));
        assertNotNull(fingerprints);
        String one = fingerprints.of(tenant, "900112222");
        assertNotNull(one);
        assertFalse(one.contains("900112222"), "never the value");
        assertEquals(one, fingerprints.of(tenant, "900112222"));
        assertNotEquals(one, fingerprints.of(tenant, "900334444"));
        assertNotEquals(one, fingerprints.of(TenantId.of(UUID.randomUUID()), "900112222"), "per entity");
    }

    @Test
    void aRefusingKeyServiceGivesNoFingerprint() {
        keys.createKeys(customer);
        var fingerprints = CaseMemoryConfig.valueFingerprints(parts(new Fingerprinter(keys)));
        keys.down(true);
        assertNull(fingerprints.of(tenant, "900112222"), "the hold is then kept");
    }

    private CaseFieldConfig.Parts parts(Fingerprinter fingerprinter) {
        return new CaseFieldConfig.Parts(null, null, null, customer, keys, fingerprinter);
    }
}
