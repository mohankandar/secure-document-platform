package com.securedoc.platform.infrastructure.delivery;

import com.documentplatform.integration.result.AttemptResult;
import com.documentplatform.integration.IntegrationCode;
import com.documentplatform.integration.result.Outcome;
import com.documentplatform.integration.config.SignIn;
import com.documentplatform.notifications.secret.SecretRef;
import com.documentplatform.outbound.Installation;
import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.integration.DestinationSettings;
import com.securedoc.platform.domain.integration.IntegrationAcknowledgementMode;
import com.securedoc.platform.domain.integration.IntegrationAuthenticationType;
import com.securedoc.platform.domain.integration.IntegrationConnection;
import com.securedoc.platform.domain.integration.IntegrationDirection;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.domain.integration.IntegrationPurpose;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0309: a document store connection presents a client certificate alone (MTLS) or together with its sign-in
 * ("also"), when the destination's profile takes MUTUAL_TLS; the engine then takes the current certificate at each
 * call. A certificate the far end refuses is LV-CFG-017; one that can't be used here is LV-CFG-016.
 */
class DestinationClientCertificateTest {

    private final TenantId tenant = TenantId.generate();
    private final String prefix = "env:LEXAVAULT_SECRET_" + tenant.value().toString().replace("-", "").toUpperCase() + "_";
    @TempDir
    Path folder;

    @BeforeEach
    void profiles() throws Exception {
        String profile;
        try (InputStream in = getClass().getResourceAsStream("/destination/records-archive-v1.profile.json")) {
            profile = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        Files.writeString(folder.resolve("archive.json"), profile);
        Files.writeString(folder.resolve("archive-mtls.json"), profile.replace("\"types\": [\"OAUTH2_CLIENT_CREDENTIALS\"]",
                "\"types\": [\"OAUTH2_CLIENT_CREDENTIALS\", \"MUTUAL_TLS\"]"));
    }

    @Test
    void aCertificateAloneIsMutualTlsWithoutAnotherSignIn() {
        IntegrationConnection c = connection("archive-mtls.json", IntegrationAuthenticationType.MTLS, null, false);
        SignIn s = destinations().resolve(c).config().signIn();
        SignIn.MutualTls m = assertInstanceOf(SignIn.MutualTls.class, s);
        assertNull(m.with());
    }

    @Test
    void alsoPresentsTheCertificateTogetherWithTheTokenSignIn() {
        IntegrationConnection c = connection("archive-mtls.json", IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS,
                prefix + "STORE", true);
        SignIn.MutualTls m = assertInstanceOf(SignIn.MutualTls.class, destinations().resolve(c).config().signIn());
        assertInstanceOf(SignIn.OAuth2ClientCredentials.class, m.with());
        // Without "also" the sign-in is the token alone, as before.
        IntegrationConnection plain = connection("archive-mtls.json", IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS,
                prefix + "STORE", false);
        assertInstanceOf(SignIn.OAuth2ClientCredentials.class, destinations().resolve(plain).config().signIn());
    }

    @Test
    void aProfileThatTakesNoCertificateRefusesOneFailClosed() {
        IntegrationConnection c = connection("archive.json", IntegrationAuthenticationType.OAUTH2_CLIENT_CREDENTIALS,
                prefix + "STORE", true);
        DestinationProfiles.NotUsable e = assertThrows(DestinationProfiles.NotUsable.class, () -> destinations().resolve(c));
        assertEquals(IntegrationCode.INT_CONFIG_INVALID.name(), e.code());
        assertTrue(e.getMessage().contains("client certificate"));
        assertThrows(com.securedoc.platform.application.exception.ValidationException.class,
                () -> destinations().checked(c), "refused on save too");
    }

    @Test
    void aCertificateNeedsAnHttpsAddress() {
        IntegrationConnection c = connection("archive-mtls.json", IntegrationAuthenticationType.MTLS, null, false);
        IntegrationConnection http = c.withDestination(null).updateConfiguration(c.name(), null, c.purpose(), c.direction(),
                        c.providerType(), c.authenticationType(), null, "http://localhost:9", null, null, true, null, null,
                        null, null, null, null, null, null, null, null, null, null, Instant.now())
                .withDestination(c.destination()).withAllowedHosts(Set.of("http://localhost"));
        DestinationProfiles.NotUsable e = assertThrows(DestinationProfiles.NotUsable.class, () -> destinations().resolve(http));
        assertEquals(IntegrationCode.INT_CONFIG_MUTUAL_TLS_INVALID.name(), e.code());
    }

    @Test
    void aRefusedCertificateIsLvCfg017AndOneThatCanNotBeUsedIsLvCfg016() {
        TechnicalDependencyException refused = ProfileDestinationDeliveryAdapter.failed(result(Outcome.SIGN_IN_FAILED,
                IntegrationCode.INT_CREDENTIAL_REFUSED), null, "test");
        assertEquals(LvErrorCode.CFG_017, LvErrorCodes.of(refused));
        for (IntegrationCode code : List.of(IntegrationCode.INT_CREDENTIAL_EXPIRED, IntegrationCode.INT_CREDENTIAL_MISSING,
                IntegrationCode.INT_CREDENTIAL_PASSWORD_WRONG, IntegrationCode.INT_CREDENTIAL_KEYSTORE_UNREADABLE)) {
            TechnicalDependencyException notUsable = ProfileDestinationDeliveryAdapter.failed(result(Outcome.NOT_CONFIGURED,
                    code), null, "test");
            assertEquals(LvErrorCode.CFG_016, LvErrorCodes.of(notUsable), code.name());
            assertEquals(code.name(), notUsable.destinationCode());
        }
        // The key service down stays what it was (try again later), not a certificate fault.
        TechnicalDependencyException down = ProfileDestinationDeliveryAdapter.failed(result(Outcome.CANT_CONNECT,
                IntegrationCode.INT_CREDENTIAL_KEY_SERVICE_FAILED), null, "test");
        assertEquals(LvErrorCode.DLV_001, LvErrorCodes.of(down));
    }

    // ---------------------------------------------------------------- helpers

    private static AttemptResult result(Outcome outcome, IntegrationCode code) {
        return new AttemptResult(java.util.UUID.randomUUID(), 1, outcome, code, null, 0, null, false, "corr-0309", null,
                null, Map.of(), Map.of(), Set.of(), Set.of(), List.of(), false);
    }

    private DestinationProfiles destinations() {
        return new DestinationProfiles(folder.toString(), new Installation(false, true, false, null, null), (t, r) -> {
            if (r == null || !r.startsWith(prefix)) throw new IllegalArgumentException("not allowed");
            return SecretRef.of(r);
        }, t -> Set.of("contract_number"));
    }

    private IntegrationConnection connection(String file, IntegrationAuthenticationType type, String secret, boolean also) {
        DestinationSettings d = new DestinationSettings(file, "records-archive-v1", "1.0.0", "https://localhost:9/token",
                "lexavault", null, null, false, false, Map.of(), List.of(), DestinationSettings.CaseLevel.REFUSE,
                List.of(), Map.of());
        return IntegrationConnection.create(tenant, "Store", null, IntegrationPurpose.DOCUMENT_STORE_DELIVERY,
                        IntegrationDirection.OUTBOUND, IntegrationProviderType.HTTP_API, type, null, "https://localhost:9", null,
                        secret, 5, 0, 24, 10, 10_000_000L, 100, IntegrationAcknowledgementMode.SUBMISSION_ACK, true,
                        Instant.now())
                .withClientCertificateAlso(also).withDestination(d).withAllowedHosts(Set.of("localhost"));
    }
}
