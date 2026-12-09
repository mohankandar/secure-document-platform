package com.securedoc.platform.domain.kinds;

import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0317 (owner 9 Dec 16:14, "nothing is locked"): with the kinds-list switch on, card number, CVV and PIN are the
 * entity's own switches and a new entity starts from the suggested settings; off, today's locks and defaults.
 */
class Task0317NothingLockedTest {

    private static final TenantId TENANT = TenantId.generate();

    @AfterEach
    void switchBackOff() {
        RedactionCatalog.useKindsList(false);
    }

    @Test
    void switchOffKeepsTodaysLocksAndDefaults() {
        RedactionCatalog.useKindsList(false);
        assertEquals(EnumSet.of(EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN),
                EnumSet.copyOf(RedactionCatalog.lockedKinds()));
        TenantRedactionPolicy policy = policy(Set.of(EntityType.SSN));
        assertTrue(policy.isEnabled(EntityType.CREDIT_CARD_NUMBER), "a locked kind is always on");
        assertTrue(RedactionCatalog.onByDefault().contains(EntityType.CREDIT_SCORE), "today's default");
        assertFalse(RedactionCatalog.onByDefault().contains(EntityType.ITIN), "today's default");
    }

    @Test
    void switchOnLocksNothingAndStartsFromTheSuggestedSettings() {
        RedactionCatalog.useKindsList(true);
        assertEquals(Set.of(), RedactionCatalog.lockedKinds());
        assertFalse(RedactionCatalog.isLocked(EntityType.CREDIT_CARD_NUMBER));
        TenantRedactionPolicy policy = policy(Set.of(EntityType.SSN));
        assertFalse(policy.isEnabled(EntityType.CREDIT_CARD_NUMBER), "the entity's own choice");
        assertFalse(policy.isEnabled(EntityType.PIN));
        assertTrue(policy.isEnabled(EntityType.SSN));
        assertEquals(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.CREDIT_CARD_NUMBER,
                        EntityType.BANK_ACCOUNT_NUMBER, EntityType.ITIN, EntityType.DRIVERS_LICENSE_NUMBER,
                        EntityType.PASSPORT_NUMBER, EntityType.NATIONAL_ID_NUMBER, EntityType.CVV, EntityType.PIN),
                EnumSet.copyOf(TenantRedactionPolicy.defaults(TENANT).enabledEntityTypes()),
                "owner 16:14 install set; PIN on (design chat 16:36)");
    }

    @Test
    void theCaseFieldRuleKeepsTheListsLockFlagEitherWay() {
        RedactionCatalog.useKindsList(true);
        assertEquals(EnumSet.of(EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN),
                EnumSet.copyOf(RedactionCatalog.lockedInList()));
    }

    private static TenantRedactionPolicy policy(Set<EntityType> enabled) {
        return new TenantRedactionPolicy(TENANT, enabled, 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }
}
