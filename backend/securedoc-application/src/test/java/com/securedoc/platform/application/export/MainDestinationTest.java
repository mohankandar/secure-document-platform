package com.securedoc.platform.application.export;

import com.securedoc.platform.domain.error.CodedStateException;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** R27-C2: where an entity's finished cases go. Fail closed: a main destination switched off never falls back. */
class MainDestinationTest {
    private static final Instant NOW = Instant.parse("2026-12-18T09:00:00Z");
    private final TenantId entity = TenantId.generate();

    @Test
    void anEntitysOwnMainDestinationIsUsedWhateverTheInstallHas() {
        IntegrationConnection folder = folder(true, NOW);
        IntegrationConnection store = store(true, NOW);
        for (boolean installFolder : List.of(true, false)) {
            assertEquals(folder, assertInstanceOf(MainDestination.EntityFolder.class,
                    MainDestination.choose(List.of(folder, split()), installFolder)).connection());
            assertEquals(store, assertInstanceOf(MainDestination.EntityStore.class,
                    MainDestination.choose(List.of(split(), store), installFolder)).connection());
        }
    }

    @Test
    void withoutOneTheInstallsFolderIsUsedWhenThereIsOneAndOtherwiseNothing() {
        assertInstanceOf(MainDestination.InstallFolder.class, MainDestination.choose(List.of(), true));
        // A split connection is not a main destination.
        assertInstanceOf(MainDestination.InstallFolder.class, MainDestination.choose(List.of(split()), true));
        assertInstanceOf(MainDestination.NotSetUp.class, MainDestination.choose(List.of(split()), false));
    }

    @Test
    void aMainDestinationSwitchedOffWaitsAndNeverFallsBackToTheInstallsFolder() {
        IntegrationConnection older = folder(false, NOW.minusSeconds(60));
        IntegrationConnection newer = store(false, NOW);
        MainDestination chosen = MainDestination.choose(List.of(older, newer), true);
        assertEquals(newer, assertInstanceOf(MainDestination.SwitchedOff.class, chosen).connection(), "the newest is named");
        // One switched on, one off: the one switched on.
        assertInstanceOf(MainDestination.EntityFolder.class, MainDestination.choose(List.of(folder(true, NOW), newer), true));
    }

    /** R27-C2 (design chat 18 Dec 08:45): a retired one is as if it were not there: the install's folder again. */
    @Test
    void aRetiredMainDestinationIsNeverUsedAndTheEntityGoesBackToTheInstallsFolder() {
        IntegrationConnection retired = folder(false, NOW).retire(NOW.plusSeconds(1));
        assertInstanceOf(MainDestination.InstallFolder.class, MainDestination.choose(List.of(retired), true));
        assertInstanceOf(MainDestination.NotSetUp.class, MainDestination.choose(List.of(retired), false));
        // A newer one switched off still waits; a new one switched on is used.
        assertInstanceOf(MainDestination.SwitchedOff.class, MainDestination.choose(List.of(retired, store(false, NOW)), true));
        assertInstanceOf(MainDestination.EntityStore.class, MainDestination.choose(List.of(retired, store(true, NOW)), true));
    }

    @Test
    void twoSwitchedOnIsRefusedNeverGuessed() {
        CodedStateException refused = assertThrows(CodedStateException.class,
                () -> MainDestination.choose(List.of(folder(true, NOW), store(true, NOW)), true));
        assertEquals(LvErrorCode.CFG_005, refused.lvCode());
    }

    private IntegrationConnection folder(boolean enabled, Instant at) {
        return IntegrationConnection.create(entity, "Own folder", null, IntegrationPurpose.DOCUMENT_STORE_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.FILE_SHARE, IntegrationAuthenticationType.NONE, null, null,
                "/share/entity-a", null, 60, 2, 24, 50, 262144000L, 500, IntegrationAcknowledgementMode.DURABLE_FILE_WRITE,
                enabled, at);
    }

    private IntegrationConnection store(boolean enabled, Instant at) {
        return IntegrationConnection.create(entity, "Store", null, IntegrationPurpose.DOCUMENT_STORE_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API, IntegrationAuthenticationType.NONE, null,
                "https://store.example.test", null, null, 60, 2, 24, 50, 262144000L, 500,
                IntegrationAcknowledgementMode.SUBMISSION_ACK, enabled, at);
    }

    private IntegrationConnection split() {
        return IntegrationConnection.create(entity, "Split share", null, IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY,
                IntegrationDirection.OUTBOUND, IntegrationProviderType.FILE_SHARE, IntegrationAuthenticationType.NONE, null, null,
                "/share/splits", null, 60, 2, 24, 50, 262144000L, 500, IntegrationAcknowledgementMode.DURABLE_FILE_WRITE, true, NOW);
    }
}
