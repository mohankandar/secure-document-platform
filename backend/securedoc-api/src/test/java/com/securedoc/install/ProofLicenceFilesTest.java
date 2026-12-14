package com.securedoc.install;

import com.documentplatform.licensing.Licence;
import com.documentplatform.licensing.LicenceBuild;
import com.documentplatform.licensing.LicenceKind;
import com.documentplatform.licensing.LicenceState;
import com.documentplatform.licensing.LicenceStatus;
import com.documentplatform.licensing.LicenceVerifier;
import com.documentplatform.licensing.TrustedKeys;
import com.documentplatform.setup.SetupCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0282: what {@link ProofLicenceFiles} makes is a production build's key and licences, in the states the proof needs. */
class ProofLicenceFilesTest {

    @TempDir
    Path work;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);

    private TrustedKeys keys(Path out) throws Exception {
        return TrustedKeys.parse(Files.readString(out.resolve(ProofLicenceFiles.KEYS_FILE)));
    }

    @Test
    void itWritesOneProductionKeyAndFourProductionLicencesInTheProofsStates() throws Exception {
        Path out = work.resolve("proof-licence");
        String keyId = ProofLicenceFiles.write(out, today, now);
        TrustedKeys keys = keys(out);
        assertEquals(List.of(keyId), List.copyOf(keys.keyIds()));
        assertFalse(keys.isDevelopmentKey(keyId), "a production key, not a development one");
        LicenceBuild.of(keys, false, now); // a production build takes it

        LicenceVerifier verifier = new LicenceVerifier(keys);
        List<LicenceState> expected = List.of(LicenceState.VALID, LicenceState.EXPIRING, LicenceState.EXPIRED_IN_GRACE,
                LicenceState.VALID);
        long version = 0;
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < ProofLicenceFiles.FILES.size(); i++) {
            Licence licence = verifier.verify(Files.readAllBytes(out.resolve(ProofLicenceFiles.FILES.get(i))),
                    ProofLicenceFiles.TENANT_ID);
            LicenceStatus status = LicenceStatus.at(licence, now);
            assertEquals(LicenceKind.PRODUCTION, licence.kind());
            assertFalse(licence.testEnvironment(), "no test mark for a production licence");
            assertEquals(expected.get(i), status.state(), ProofLicenceFiles.FILES.get(i));
            assertTrue(status.intakeAllowed(), "intake goes on in each, the grace included");
            assertTrue(licence.version() > version, "each replaces the one before");
            assertTrue(ids.add(licence.licenceId()), "each has its own licence id, or the store keeps the one before: "
                    + licence.licenceId());
            version = licence.version();
            assertEquals(ProofLicenceFiles.SLOTS, licence.entitySlots().stream().map(s -> s.slotId()).toList());
            assertTrue(licence.slot(ProofLicenceFiles.NOT_LICENSED_SLOT).isEmpty());
        }
        assertTrue(LicenceStatus.at(verifier.verify(Files.readAllBytes(out.resolve("licence-2-expiring.json")),
                ProofLicenceFiles.TENANT_ID), now).daysUntilExpiry().getAsLong() <= 30);
        String properties = Files.readString(out.resolve("proof-licence.properties"));
        assertTrue(properties.contains("key-id=" + keyId) && properties.contains("not-licensed-slot=ENT-PROOF-0003"), properties);
        try (var files = Files.list(out)) {
            for (Path f : files.toList()) assertFalse(Files.readString(f).contains("PRIVATE"), "no private key is written: " + f);
        }
    }

    @Test
    void itNeverReplacesAKeysFile() throws Exception {
        Path out = Files.createDirectories(work.resolve("taken"));
        Files.writeString(out.resolve(ProofLicenceFiles.KEYS_FILE), "{}");
        assertThrows(IllegalStateException.class, () -> ProofLicenceFiles.write(out, today, now));
        assertEquals("{}", Files.readString(out.resolve(ProofLicenceFiles.KEYS_FILE)));
    }

    /** Setup "plan" with no database: it checks the licence and the sign-in file before it reads any database setting. */
    private String plan(LicenceBuild build, Path licence, String issuer) throws Exception {
        Path signin = work.resolve("signin");
        Files.createDirectories(signin);
        Files.writeString(signin.resolve("roles.csv"), """
                # Format: platform-role-mapping/1
                # Product: LEXAVAULT
                entity_id,entity_name,group,role
                ENT-PROOF-0001,,BusinessAdmins,BUSINESS_ADMIN
                ENT-PROOF-0002,,BusinessAdmins,BUSINESS_ADMIN
                ENT-PROOF-0003,,BusinessAdmins,BUSINESS_ADMIN
                *,,PlatformOperationsAdmins,PLATFORM_OPERATIONS_ADMIN
                """);
        Files.writeString(signin.resolve("signin.json"), """
                {"format": "platform-signin/1", "tenantId": "TEN-PROOF-0001", "mode": "direct",
                 "loginSystem": {"type": "OIDC", "issuer": "%s", "providerId": "proof-kc"},
                 "products": {"LEXAVAULT": {"browserClientId": "lexavault-web", "apiAudience": "lexavault-api",
                   "roleMappingFile": "roles.csv"}}}
                """.formatted(issuer));
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        PrintStream print = new PrintStream(text, true, StandardCharsets.UTF_8);
        new SetupCommand(Map.of(), Clock.systemUTC(), build).run(List.of("plan", "--licence", licence.toString(),
                "--signin", signin.resolve("signin.json").toString(), "--product", "LEXAVAULT",
                "--product-roles", DemoStepTest.REPO.resolve("install/demo/product-roles-development.json").toString(),
                "--config-out", work.resolve("t.properties").toString(), "--run-log", work.resolve("runs.log").toString(),
                "--no-customer-keys"), print, print);
        return text.toString(StandardCharsets.UTF_8);
    }

    @Test
    void aProductionBuildTrustingTheKeyTakesTheLicenceButRefusesAnHttpLoginSystem() throws Exception {
        Path out = work.resolve("proof-licence");
        ProofLicenceFiles.write(out, today, now);
        LicenceBuild production = LicenceBuild.of(keys(out), false, now);
        Path licence = out.resolve(ProofLicenceFiles.FILES.get(0));

        String https = plan(production, licence, "https://localhost:18443/realms/lv114");
        assertTrue(https.contains("SETUP_DB_SETTINGS_MISSING"), "past the licence and the sign-in file: " + https);

        String http = plan(production, licence, "http://localhost:18180/realms/lv114");
        assertTrue(http.contains("SETUP_HTTP_ISSUER_NOT_ALLOWED"), "a production key gets no http login system: " + http);

        String dev = plan(TestBuild.development(), licence, "https://localhost:18443/realms/lv114");
        assertTrue(dev.contains("LICENCE_UNKNOWN_KEY_ID"), "the development build does not trust the proof's key: " + dev);
    }
}
