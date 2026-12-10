package com.securedoc.platform.application.detection.kinds;

import com.securedoc.platform.application.detection.service.ValueShapes;
import com.securedoc.platform.domain.kinds.KindsList;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Properties;

import static com.securedoc.platform.application.detection.kinds.ProofCheck.Result.FAILED;
import static com.securedoc.platform.application.detection.kinds.ProofCheck.Result.MASKED;
import static com.securedoc.platform.application.detection.kinds.ProofCheck.Result.NOT_THIS;
import static com.securedoc.platform.application.detection.kinds.ProofCheck.Result.NO_PROOF;
import static com.securedoc.platform.application.detection.kinds.ProofCheck.Result.PASSED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0317: the proof checks by name, and the startup check of the kinds list against them. Made-up values only. */
class Task0317ProofChecksTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);

    @Test
    void theShippedListNamesOnlyPlugInsThisReleaseHolds() {
        KindsList list = KindsList.builtIn();
        assertSame(list, KindsListCheck.verify(list));
    }

    @Test
    void eachProofAnswersAsTodaysCheck() {
        assertEquals(PASSED, check("luhn", "4111 1111 1111 1111"));
        assertEquals(FAILED, check("luhn", "4111 1111 1111 1112"), "a misread or another number");
        assertEquals(PASSED, check("aba", "011000015"));
        assertEquals(FAILED, check("aba", "011000016"));
        assertEquals(PASSED, check("ssn-rules", "234-56-7890"));
        assertEquals(FAILED, check("ssn-rules", "000-56-7890"));
        assertEquals(MASKED, check("ssn-rules", "XXX-XX-7890"));
        assertEquals(PASSED, check("itin-rules", "912-78-1234"));
        assertEquals(PASSED, check("valid-date", "03/14/1972"));
        assertEquals(NOT_THIS, check("valid-date", "03/14/2030"));
        assertEquals(PASSED, check("ein-prefix", "12-3456789"));
        assertEquals(FAILED, check("ein-prefix", "07-3456789"), "07 is never issued");
        assertEquals(MASKED, check("ein-prefix", "XX-XXX6789"));
        assertEquals(NOT_THIS, check("ein-prefix", "phone"));
        assertEquals(NO_PROOF, check("label-only", "12345"));
        assertEquals(NO_PROOF, check("none", "anything"));
        assertEquals(NO_PROOF, check("mrz-zone", "no zone here"));
    }

    @Test
    void theEinPrefixHasOneCopy() {
        for (int prefix = 0; prefix < 100; prefix++) {
            boolean never = List.of(0, 7, 8, 9, 17, 18, 19, 28, 29, 49, 69, 70, 78, 79, 89, 96, 97).contains(prefix);
            assertEquals(!never, ValueShapes.validEinPrefix(prefix), "prefix " + prefix);
        }
    }

    @Test
    void aKindsBestProofWins() {
        assertEquals(PASSED, ProofChecks.check(List.of("mrz-zone", "id-shape"), "D1234567", TODAY));
        assertEquals(NO_PROOF, ProofChecks.check(List.of(), "D1234567", TODAY));
    }

    @Test
    void aListNamingAPlugInThisReleaseDoesNotHoldIsRefused() throws IOException {
        Properties proof = shipped();
        proof.setProperty("kind.SSN.proof", "ssn-rules|mod-97");
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> KindsListCheck.verify(KindsList.read(proof)));
        assertTrue(e.getMessage().contains("SSN") && e.getMessage().contains("mod-97"), e.getMessage());

        Properties finder = shipped();
        finder.setProperty("kind.SSN.finders", "pattern|crystal-ball");
        assertThrows(IllegalStateException.class, () -> KindsListCheck.verify(KindsList.read(finder)));

        Properties shapeless = shipped();
        shapeless.remove("kind.CVV.shapes");
        assertThrows(IllegalStateException.class, () -> KindsListCheck.verify(KindsList.read(shapeless)),
                "a pattern-found kind needs shapes");
    }

    @Test
    void everyProofTheCodeHoldsIsNamedOnce() {
        assertEquals(List.of("luhn", "aba", "ssn-rules", "itin-rules", "valid-date", "id-shape", "ein-prefix",
                "mrz-zone", "label-only", "none"), List.copyOf(ProofChecks.names()));
        assertFalse(ProofChecks.named("mod-97").isPresent(), "later, with its own proof");
    }

    private static ProofCheck.Result check(String name, String value) {
        return ProofChecks.named(name).orElseThrow().check(value, TODAY);
    }

    private static Properties shipped() throws IOException {
        Properties p = new Properties();
        try (var in = KindsList.class.getClassLoader().getResourceAsStream(KindsList.RESOURCE)) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return p;
    }
}
