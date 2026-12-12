package com.securedoc.platform.domain.integration;

import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0310 (R14): a routed-document destination's checks are destination data, checked on save. */
class DerivedDeliveryChecksTest {

    private static DerivedDeliveryChecks.PresenceCheck check(String method, String path, List<Integer> present, List<Integer> absent) {
        return new DerivedDeliveryChecks.PresenceCheck(method, path, present, absent);
    }

    @Test
    void aPresenceCheckNamesTheDocumentOnceUnderTheDestinationsAddress() {
        var ok = check(null, "/documents/{sourceDerivedDocumentId}", List.of(200, 200), List.of(404));
        assertEquals("GET", ok.method());
        assertEquals(List.of(200), ok.present());
        assertEquals("/documents/derived-1", ok.pathFor("derived-1"));
        assertEquals("HEAD", check("head", "/d/{sourceDerivedDocumentId}", List.of(204), List.of(404, 410)).method());

        for (String path : new String[] {"documents/{sourceDerivedDocumentId}", "/documents", "/../{sourceDerivedDocumentId}",
                "//other.host/{sourceDerivedDocumentId}", "/{sourceDerivedDocumentId}/{sourceDerivedDocumentId}",
                "/d/{sourceDerivedDocumentId}?x=1", "/d/{other}/{sourceDerivedDocumentId}", "https://x/{sourceDerivedDocumentId}"}) {
            assertThrows(IllegalArgumentException.class, () -> check("GET", path, List.of(200), List.of(404)), path);
        }
        assertThrows(IllegalArgumentException.class, () -> check("POST", "/d/{sourceDerivedDocumentId}", List.of(200), List.of(404)));
        assertThrows(IllegalArgumentException.class, () -> check("GET", "/d/{sourceDerivedDocumentId}", List.of(200), List.of(200)),
                "one status can't mean both");
        assertThrows(IllegalArgumentException.class, () -> check("GET", "/d/{sourceDerivedDocumentId}", List.of(200), List.of()),
                "a clear no is needed");
        assertThrows(IllegalArgumentException.class, () -> check("GET", "/d/{sourceDerivedDocumentId}", List.of(200), List.of(500)),
                "a 5xx is never a clear answer");
        assertThrows(IllegalArgumentException.class, () -> ok.pathFor("../x"));
    }

    @Test
    void onlyARoutedDocumentDestinationOverHttpHasChecks() {
        var checks = new DerivedDeliveryChecks(true, null);
        IntegrationConnection routed = connection(IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationProviderType.HTTP_API);
        assertTrue(routed.withDerivedChecks(checks).derivedChecks().expectContinue());
        assertTrue(routed.withDerivedChecks(checks).setEnabled(false, Instant.now()).derivedChecks().expectContinue(),
                "kept when the connection changes");
        assertThrows(IllegalArgumentException.class,
                () -> connection(IntegrationPurpose.DERIVED_DOCUMENT_DELIVERY, IntegrationProviderType.FILE_SHARE).withDerivedChecks(checks));
        assertThrows(IllegalArgumentException.class,
                () -> connection(IntegrationPurpose.DOCUMENT_STORE_DELIVERY, IntegrationProviderType.HTTP_API).withDerivedChecks(checks));
    }

    private static IntegrationConnection connection(IntegrationPurpose purpose, IntegrationProviderType provider) {
        return IntegrationConnection.create(TenantId.generate(), "Routed", null, purpose, IntegrationDirection.OUTBOUND,
                provider, IntegrationAuthenticationType.NONE, null,
                provider == IntegrationProviderType.HTTP_API ? "https://example.test/in" : null,
                provider == IntegrationProviderType.FILE_SHARE ? "C:/routed" : null, null, 5, 1, 24, 10, 10_000_000L, 100,
                IntegrationAcknowledgementMode.DESTINATION_RECEIPT, false, Instant.now());
    }
}
