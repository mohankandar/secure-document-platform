package com.securedoc.platform.domain.business;

import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0062 (R1): the catalog, the packs, the locked items and the styles. */
class RedactionCatalogTest {

    private static final TenantId TENANT = TenantId.generate();

    @Test
    void theCatalogHasElevenKindsAndTheRemovedOnesAreGone() {
        assertEquals(11, RedactionCatalog.entries().size());
        assertTrue(Arrays.stream(EntityType.values()).map(Enum::name)
                .noneMatch(Set.of("FINANCIAL_ACCOUNT", "GOVERNMENT_ID")::contains));
        // Architecture v2 (owner 17 Dec): routing number, EIN, person name, signature and face photo are no kind.
        for (EntityType removed : EnumSet.of(EntityType.BANK_ROUTING_NUMBER, EntityType.EIN, EntityType.PERSON_NAME,
                EntityType.SIGNATURE, EntityType.FACE_PHOTO)) {
            assertFalse(RedactionCatalog.kinds().contains(removed), removed + " is no kind");
            assertFalse(RedactionCatalog.onByDefault().contains(removed), removed + " is never on");
        }
        // Task 0103 (owner's rule 3): the AI is asked for every kind found in text; only the image kinds are not. Task
        // 0291: nor the national ID number yet (its own label and the card's zone; the AI's turn needs its own proof).
        assertEquals(EnumSet.complementOf(EnumSet.of(EntityType.SIGNATURE, EntityType.FACE_PHOTO,
                        EntityType.NATIONAL_ID_NUMBER)).stream()
                        .filter(RedactionCatalog.kinds()::contains).collect(java.util.stream.Collectors.toSet()),
                RedactionCatalog.askedOfAi());
        assertEquals(Set.of(), RedactionCatalog.alwaysReviewed());
        assertTrue(RedactionCatalog.entries().stream().allMatch(e -> e.defaultStyle() == RedactionStyle.REMOVE_FULLY),
                "today's behaviour is the default style");
    }

    @Test
    void theNationalIdNumberIsOnByDefaultAndOnForAnEntityWithNoRowForIt() {
        // Task 0291 (owner 8 Dec 21:03): on by default, like SSN; an entity stored before it has no row: on.
        assertTrue(RedactionCatalog.onByDefault().contains(EntityType.NATIONAL_ID_NUMBER));
        assertTrue(TenantRedactionPolicy.defaults(TENANT).enabledEntityTypes().contains(EntityType.NATIONAL_ID_NUMBER));
        assertEquals(Set.of(EntityType.NATIONAL_ID_NUMBER), RedactionCatalog.onWhenNotStored());
        assertFalse(RedactionCatalog.isLocked(EntityType.NATIONAL_ID_NUMBER), "an entity can turn it off");
        assertFalse(TenantRedactionPolicy.defaultsBeforeCatalog(TENANT).enabledEntityTypes()
                .contains(EntityType.NATIONAL_ID_NUMBER), "the defaults of before the catalog are unchanged");
    }

    @Test
    void lockedItemsAreTheCardNumberTheCvvAndThePin() {
        Set<EntityType> locked = EnumSet.of(EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN);
        assertEquals(locked, RedactionCatalog.lockedKinds());
        for (EntityType kind : locked) {
            assertFalse(RedactionCatalog.lastFourAllowed().contains(kind));
            assertThrows(IllegalArgumentException.class, () -> policy(Set.of(EntityType.SSN), Set.of(kind), true),
                    kind + " never keeps its last four");
        }
        assertTrue(policy(Set.of(EntityType.SSN), Set.of(), true).enabledEntityTypes().containsAll(locked),
                "on although not chosen");
        // Task 0099 (changed from 0062): a locked item is never delivered, also for an entity from before the catalog.
        assertEquals(EnumSet.of(EntityType.SSN, EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN),
                EnumSet.copyOf(policy(Set.of(EntityType.SSN), Set.of(), false).enabledEntityTypes()),
                "an entity from before the catalog keeps its kinds, and the locked items are on");
        assertTrue(TenantRedactionPolicy.defaults(TENANT).enabledEntityTypes().containsAll(locked));
        assertEquals(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.CREDIT_CARD_NUMBER,
                        EntityType.CREDIT_SCORE, EntityType.CVV, EntityType.PIN),
                EnumSet.copyOf(TenantRedactionPolicy.defaultsBeforeCatalog(TENANT).enabledEntityTypes()));
    }

    @Test
    void onlyNumbersWithFourSpareDigitsCanKeepTheLastFour() {
        assertEquals(EnumSet.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER, EntityType.ITIN,
                EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER, EntityType.NATIONAL_ID_NUMBER),
                RedactionCatalog.lastFourAllowed());
        for (EntityType kind : RedactionCatalog.kinds()) {
            if (RedactionCatalog.lastFourAllowed().contains(kind)) {
                assertEquals(RedactionStyle.KEEP_LAST_FOUR, policy(Set.of(kind), Set.of(kind), true).styleOf(kind));
            }
            assertEquals(RedactionStyle.REMOVE_FULLY, policy(Set.of(EntityType.SSN), Set.of(), true).styleOf(kind));
        }
    }

    @Test
    void everyPackIsMadeOfCatalogKindsAndSaysWhatItDoesNotCover() {
        assertEquals(EnumSet.of(EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN),
                EnumSet.copyOf(RegulationPack.PCI_DSS.kinds()));
        assertEquals(EnumSet.of(EntityType.SSN, EntityType.ITIN, EntityType.DATE_OF_BIRTH,
                EntityType.BANK_ACCOUNT_NUMBER, EntityType.CREDIT_CARD_NUMBER),
                EnumSet.copyOf(RegulationPack.FRCP_5_2.kinds()));
        assertEquals(EnumSet.of(EntityType.SSN, EntityType.ITIN, EntityType.DATE_OF_BIRTH,
                EntityType.BANK_ACCOUNT_NUMBER, EntityType.CREDIT_CARD_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.PASSPORT_NUMBER, EntityType.NATIONAL_ID_NUMBER), EnumSet.copyOf(RegulationPack.HIPAA.kinds()));
        assertEquals(EnumSet.complementOf(notIn()), EnumSet.copyOf(RegulationPack.GLBA.kinds()));
        assertEquals(Set.of(), RegulationPack.FRCP_5_2.suggested());
        for (RegulationPack pack : RegulationPack.values()) {
            assertTrue(pack.suggested().stream().noneMatch(pack.kinds()::contains), "a suggestion is not turned on");
            assertTrue(RedactionCatalog.kinds().containsAll(pack.kinds()), pack.name());
            assertFalse(pack.covers().isBlank());
            assertTrue(pack.notCovered().contains("not found"), pack.name());
        }
    }

    /** Everything that is not a catalog kind, and these kinds. */
    private static EnumSet<EntityType> notIn(EntityType... kinds) {
        EnumSet<EntityType> out = EnumSet.allOf(EntityType.class);
        out.removeAll(RedactionCatalog.kinds());
        out.addAll(java.util.List.of(kinds));
        return out;
    }

    private static TenantRedactionPolicy policy(Set<EntityType> enabled, Set<EntityType> lastFour, boolean locked) {
        return new TenantRedactionPolicy(TENANT, enabled, 0.8, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true,
                PageBatchSettings.DEFAULTS, Set.of(), lastFour, locked);
    }
}
