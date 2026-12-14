package com.securedoc.install;

import com.documentplatform.licensing.Allowance;
import com.documentplatform.licensing.AllowanceType;
import com.documentplatform.licensing.Deployment;
import com.documentplatform.licensing.EntitySlot;
import com.documentplatform.licensing.Licence;
import com.documentplatform.licensing.LicenceKind;
import com.documentplatform.licensing.LicenceType;
import com.documentplatform.licensing.TrustedKeys;
import com.securedoc.platform.infrastructure.identity.LexaVaultProduct;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Task 0282: the licences of the production-shaped install proof. Runs only when asked, from {@code backend/securedoc-api}
 * after the modules are built:
 *
 * <pre>mvn surefire:test -Dtest=ProofLicenceFiles -Dlexavault.proof.licence.out=DIR</pre>
 *
 * A throwaway key pair is made on the spot. Its private key signs the proof's four licences and is then dropped, so it
 * exists nowhere: no other licence can ever be signed for a build that trusts it. Only public files are written to DIR:
 * {@code licence-keys.json} (the key, <b>not</b> a development key: the proof puts it where a release puts the production
 * keys, and builds without {@code -Pdev-build}), the licences, and {@code proof-licence.properties} (ids and slots).
 *
 * <p>The licences are for the proof's own customer ({@code TEN-PROOF-0001}), kind PRODUCTION, dated from today (UTC):
 * 1 valid for a year, 2 expiring in 20 days (inside the 30-day warning), 3 ended 5 days ago (in the 30-day grace),
 * 4 valid again. Each a higher version, so each replaces the one before, as a renewal does. PR #81 (13 Dec, B's 22:28):
 * each also has its own licence id ({@code LIC-LV-PROOF-000n}): platform-core 1.3.0's licence store answers
 * ALREADY_STORED for a file whose id is the licence in force, whatever its version, so with one id v2-v4 never counted.
 */
class ProofLicenceFiles {

    static final String TENANT_ID = "TEN-PROOF-0001";
    static final List<String> SLOTS = List.of("ENT-PROOF-0001", "ENT-PROOF-0002");
    /** Named in the proof's role mapping, not in any of its licences: activating it must be refused. */
    static final String NOT_LICENSED_SLOT = "ENT-PROOF-0003";
    static final String KEYS_FILE = "licence-keys.json";

    /** The four licences, in the order the proof stores them. */
    static final List<String> FILES = List.of("licence-1-valid.json", "licence-2-expiring.json", "licence-3-grace.json",
            "licence-4-valid.json");

    @Test
    @EnabledIfSystemProperty(named = "lexavault.proof.licence.out", matches = ".+")
    void writeProofLicences() throws Exception {
        write(Path.of(System.getProperty("lexavault.proof.licence.out")), LocalDate.now(ZoneOffset.UTC),
                Instant.now().truncatedTo(ChronoUnit.SECONDS));
    }

    /** Writes the files; refuses a folder that already holds a keys file, so it never replaces one. Answers the key id. */
    static String write(Path out, LocalDate today, Instant issuedAt) throws Exception {
        if (Files.exists(out.resolve(KEYS_FILE))) {
            throw new IllegalStateException(out.resolve(KEYS_FILE) + " exists: the proof's key is made new each time");
        }
        Files.createDirectories(out);
        String keyId = "proof-lexavault-" + HexFormat.of().formatHex(SecureRandom.getInstanceStrong().generateSeed(4));
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Map<String, Licence> licences = licences(keyId, today, issuedAt);
        for (Map.Entry<String, Licence> e : licences.entrySet()) {
            write(out.resolve(e.getKey()), DemoFilesGenerator.sign(e.getValue(), pair.getPrivate()));
        }
        // Production keys: none is marked as a development key.
        write(out.resolve(KEYS_FILE), TrustedKeys.of(Map.of(keyId, pair.getPublic())).toJson());
        write(out.resolve("proof-licence.properties"), "# Task 0282: the production-shaped install proof's licences (public).\n"
                + "key-id=" + keyId + "\ntenant-id=" + TENANT_ID + "\nslots=" + String.join(",", SLOTS)
                + "\nnot-licensed-slot=" + NOT_LICENSED_SLOT + "\nmade-on=" + today + "\nfiles=" + String.join(",", FILES) + "\n");
        return keyId;
    }

    static Map<String, Licence> licences(String keyId, LocalDate today, Instant issuedAt) {
        Map<String, Licence> out = new LinkedHashMap<>();
        out.put(FILES.get(0), licence(1, today.minusDays(1), today.plusDays(365), keyId, issuedAt));
        out.put(FILES.get(1), licence(2, today.minusDays(1), today.plusDays(20), keyId, issuedAt));
        out.put(FILES.get(2), licence(3, today.minusDays(60), today.minusDays(5), keyId, issuedAt));
        out.put(FILES.get(3), licence(4, today.minusDays(1), today.plusDays(365), keyId, issuedAt));
        return out;
    }

    private static Licence licence(long version, LocalDate startsOn, LocalDate expiresOn, String keyId, Instant issuedAt) {
        List<Allowance> allowance = List.of(new Allowance(LexaVaultProduct.CODE, AllowanceType.PAGES_PER_MONTH, 1000));
        return new Licence(String.format("LIC-LV-PROOF-%04d", version), version, "LexaVault Install Proof Customer", TENANT_ID,
                List.of(LexaVaultProduct.CODE), SLOTS.stream().map(slot -> new EntitySlot(slot, allowance)).toList(),
                LicenceType.SUBSCRIPTION, LicenceKind.PRODUCTION, startsOn, expiresOn, null, // a subscription has no updates-until
                Deployment.ON_PREM, keyId, issuedAt);
    }

    private static void write(Path file, String text) throws IOException {
        Files.writeString(file, text.endsWith("\n") ? text : text + "\n", StandardCharsets.UTF_8);
    }
}
