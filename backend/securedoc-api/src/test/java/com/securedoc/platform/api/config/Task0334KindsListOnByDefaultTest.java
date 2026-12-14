package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.roles.AssistantConfig;
import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.kinds.KindsList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mock.env.MockEnvironment;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0334 (design chat 11 Dec 23:35; owner 9 Dec 16:14): the kinds-list switch is on unless an install sets it off, so
 * a fresh install's new entity gets exactly the owner's list (the kinds list's {@code suggested} column). One place
 * holds the default ({@link KindsList#ON_UNLESS_SET}); every reader of the switch in the wiring uses it.
 */
class Task0334KindsListOnByDefaultTest {

    /** The owner's install list (Path Review, 9 Dec): on SSN, ITIN, DOB, card, CVV, bank account, DL/state ID, passport, national ID, PIN. */
    private static final EnumSet<EntityType> OWNERS_LIST = EnumSet.of(EntityType.SSN, EntityType.ITIN,
            EntityType.DATE_OF_BIRTH, EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.BANK_ACCOUNT_NUMBER,
            EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER, EntityType.NATIONAL_ID_NUMBER, EntityType.PIN);

    private static final String EXPECTED = "${securedoc.detection.kinds-list.enabled:true}";

    @AfterEach
    void switchBack() {
        RedactionCatalog.useKindsList(false);
    }

    @Test
    void everyReaderOfTheSwitchDefaultsToOn() {
        assertEquals("securedoc.detection.kinds-list.enabled", KindsList.SWITCH);
        assertEquals("true", KindsList.ON_UNLESS_SET);
        List<String> readers = switchReaders();
        assertEquals(3, readers.size(), "kindsList, the business admin service and detection read the switch: " + readers);
        readers.forEach(value -> assertEquals(EXPECTED, value));
    }

    @Test
    void aFreshInstallSwitchesItOnAndAnInstallMaySetItOff() {
        assertEquals("true", new MockEnvironment().resolvePlaceholders(EXPECTED));
        assertEquals("false", new MockEnvironment().withProperty(KindsList.SWITCH, "false").resolvePlaceholders(EXPECTED));
    }

    @Test
    void aNewEntityOfAFreshInstallGetsExactlyTheOwnersList() {
        boolean fresh = Boolean.parseBoolean(new MockEnvironment().resolvePlaceholders(EXPECTED));
        new AssistantConfig().kindsList(fresh);
        EnumSet<EntityType> kinds = EnumSet.copyOf(TenantRedactionPolicy.defaults(TenantId.generate()).enabledEntityTypes());
        assertEquals(OWNERS_LIST, kinds);
        for (EntityType off : List.of(EntityType.BANK_ROUTING_NUMBER, EntityType.EIN, EntityType.CREDIT_SCORE,
                EntityType.PHONE_NUMBER, EntityType.EMAIL_ADDRESS, EntityType.ADDRESS, EntityType.PERSON_NAME)) {
            assertFalse(kinds.contains(off), off + " is off at install");
        }
        // The other effects of the switch (stated in the report): nothing is locked; card, CVV and PIN are the
        // entity's own audited switches.
        assertTrue(RedactionCatalog.lockedKinds().isEmpty());
    }

    @Test
    void anInstallThatSetsTheSwitchOffKeepsTheOldDefaults() {
        new AssistantConfig().kindsList(false);
        EnumSet<EntityType> kinds = EnumSet.copyOf(TenantRedactionPolicy.defaults(TenantId.generate()).enabledEntityTypes());
        assertFalse(kinds.contains(EntityType.BANK_ACCOUNT_NUMBER));
        assertTrue(kinds.contains(EntityType.CREDIT_SCORE));
        assertEquals(EnumSet.of(EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN),
                EnumSet.copyOf(RedactionCatalog.lockedKinds()));
    }

    private static List<String> switchReaders() {
        List<String> found = new ArrayList<>();
        // Task C3: the wiring is split by role; the business admin service stays in ApplicationServiceConfig.
        for (Class<?> config : List.of(ApplicationServiceConfig.class, AssistantConfig.class)) {
            for (Method method : config.getDeclaredMethods()) {
                for (Parameter parameter : method.getParameters()) {
                    Value value = parameter.getAnnotation(Value.class);
                    if (value != null && value.value().contains("kinds-list.enabled")) {
                        found.add(value.value());
                    }
                }
            }
        }
        return found;
    }
}
