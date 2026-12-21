package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0180 (owner 3 Dec 09:38): the final check's wide net holds a readable SSN or card shape near an SSN or card word
 * even when the label rules bound nothing. The rule reader here finds nothing (the v6d-26 blind spot). Made-up values.
 */
class Task0180WideNetTest {
    // Made up for these tests (an ascending-digit pattern, not a real number).
    private static final String MADE_UP_SSN = "234-56-7891";

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    @Test
    void theV6d26PaystubsLabelledLastFourLeftReadableIsHeld() {
        PageText page = new Page().row(0.20, "SSN", 0.08, "XXX-XX-5130", 0.13, "Pay", 0.40, "Date", 0.44,
                "03/14/2026", 0.49).build();
        List<Finding> held = run(page, List.of(), policy(true, EntityType.SSN));
        assertEquals(1, held.size());
        Finding f = held.get(0);
        assertEquals(EntityType.SSN, f.entityType());
        assertTrue(f.location().hasBoundingBox(), "held as itself, with its box");
        assertEquals(FindingPlacement.SHAPE_NEAR_KIND_WORD, f.placement().reason());
        assertEquals("SSN", f.placement().labelWords());
    }

    @Test
    void theV6d26RereadOfOneWordPerCharacterWithARulingLineBeforeTheLabelIsHeld() {
        // The page replay of v6d-26's finished paystub (task 0181 tool): the re-read gives one word per character,
        // the table's ruling line reads as "I" in front of "SSN" and the second dash is lost: "ISSN | XXX-XX5130".
        String text = "Employee\nISSN | XXX-XX5130";
        List<TextSpan> spans = new ArrayList<>();
        spans.add(new TextSpan(0, 8, 0.074, 0.177, 0.056, 0.009, 0.95));
        double[] lefts = {0.067, 0.071, 0.082, 0.094};
        double[] widths = {0.005, 0.011, 0.011, 0.012};
        for (int i = 0; i < 4; i++) spans.add(new TextSpan(9 + i, 10 + i, lefts[i], 0.195, widths[i], 0.014, 0.9));
        spans.add(new TextSpan(14, 15, 0.159, 0.192, 0.049, 0.013, 0.5));
        double left = 0.214;
        for (int i = 16; i < text.length(); i++) {
            double w = text.charAt(i) == '-' ? 0.004 : 0.008;
            spans.add(new TextSpan(i, i + 1, left, 0.193, w, 0.006, 0.9));
            left += w;
        }
        PageText page = new PageText(1, 612, 792, text, spans, TextExtractionPort.ExtractionSource.OCR, 0.9);
        List<Finding> held = run(page, List.of(), policy(true, EntityType.SSN));
        assertEquals(1, held.size());
        assertEquals(FindingPlacement.SHAPE_NEAR_KIND_WORD, held.get(0).placement().reason());
        assertEquals("SSN", held.get(0).placement().labelWords());
    }

    @Test
    void separateWordsNeverJoinIntoAKindWord() {
        // "S", "S", "N" a space apart are three words, not "SSN": nothing is held.
        PageText page = new Page().row(0.20, "S", 0.08, "S", 0.10, "N", 0.12, MADE_UP_SSN, 0.20).build();
        assertEquals(0, run(page, List.of(), policy(true, EntityType.SSN)).size());
    }

    @Test
    void aMaskedLastFourIsNotHeldWhenTheEntityLeavesLastFoursReadable() {
        PageText page = new Page().row(0.20, "SSN", 0.08, "XXX-XX-5130", 0.13).build();
        assertTrue(run(page, List.of(), policy(false, EntityType.SSN)).isEmpty());
    }

    @Test
    void aCoveredSsnRaisesNothing() {
        PageText page = new Page().row(0.20, "Social", 0.08, "Security", 0.13, "Number", 0.20, "[REDACTED]", 0.27)
                .build();
        assertTrue(run(page, List.of(), policy(true, EntityType.SSN)).isEmpty());
    }

    @Test
    void aRuleOutLabelKeepsItsNumberEvenUnderAnSsnWord() {
        // "Loan # 123-45-6789"-style: the loan number is not an SSN, whatever stands above it.
        PageText page = new Page().row(0.20, "Borrower", 0.08, "Social", 0.16, "Security", 0.22)
                .row(0.22, "Loan", 0.08, "#", 0.12, MADE_UP_SSN, 0.14).build();
        assertTrue(run(page, List.of(), policy(true, EntityType.SSN)).isEmpty());
    }

    @Test
    void anSsnShapeUnderAnOcrGarbledSsnWordIsHeld() {
        // The word on the row above, read one character off ("Securlty"): the label rules don't bind it.
        PageText page = new Page().row(0.20, "S0cial", 0.08, "Securlty", 0.15)
                .row(0.22, "234", 0.08, "56", 0.12, "7891", 0.15).build();
        List<Finding> held = run(page, List.of(), policy(true, EntityType.SSN));
        assertEquals(1, held.size());
        assertEquals("SOCIAL", held.get(0).placement().labelWords());
    }

    @Test
    void anSsnShapeTwoRowsBelowTheWordOrWithNoWordIsNotHeld() {
        PageText far = new Page().row(0.20, "SSN", 0.08).row(0.22, "Branch", 0.08, "North", 0.14)
                .row(0.24, MADE_UP_SSN, 0.08).build();
        assertTrue(run(far, List.of(), policy(true, EntityType.SSN)).isEmpty());
        PageText none = new Page().row(0.20, "Order", 0.08, MADE_UP_SSN, 0.14).build();
        assertTrue(run(none, List.of(), policy(true, EntityType.SSN)).isEmpty());
    }

    @Test
    void aFullCardNearACardWordIsHeldAMaskedOneIsNot() {
        PageText full = new Page().row(0.30, "Visa", 0.08, "4111", 0.13, "1111", 0.18, "1111", 0.23, "1111", 0.28)
                .build();
        List<Finding> held = run(full, List.of(), policy(true, EntityType.CREDIT_CARD_NUMBER));
        assertEquals(1, held.size());
        assertEquals(EntityType.CREDIT_CARD_NUMBER, held.get(0).entityType());
        PageText masked = new Page().row(0.30, "Visa", 0.08, "****", 0.13, "****", 0.18, "****", 0.23, "1111", 0.28)
                .build();
        assertTrue(run(masked, List.of(), policy(true, EntityType.CREDIT_CARD_NUMBER)).isEmpty());
        // A number failing the check digit is no card.
        PageText bad = new Page().row(0.30, "Card", 0.08, "4111", 0.13, "1111", 0.18, "1111", 0.23, "1112", 0.28)
                .build();
        assertTrue(run(bad, List.of(), policy(true, EntityType.CREDIT_CARD_NUMBER)).isEmpty());
    }

    @Test
    void aKindTurnedOffIsNotHeld() {
        PageText page = new Page().row(0.20, "SSN", 0.08, MADE_UP_SSN, 0.13).build();
        assertTrue(run(page, List.of(), policy(true, EntityType.DATE_OF_BIRTH)).isEmpty());
    }

    @Test
    void aValueTheRulesAlreadyHoldIsHeldOnceAsTheRulesFoundIt() {
        PageText page = new Page().row(0.20, "SSN", 0.08, MADE_UP_SSN, 0.13).build();
        int start = page.text().indexOf("234");
        SensitiveDataDetectionPort.DetectedEntity rule = new SensitiveDataDetectionPort.DetectedEntity("SSN", 1, start,
                start + 11, 0.9, "own-label-rule", "1", null, "SSN");
        List<Finding> held = run(page, List.of(rule), policy(true, EntityType.SSN));
        assertEquals(1, held.size());
        assertEquals(FindingPlacement.LEFT_READABLE, held.get(0).placement().reason());
    }

    @Test
    void oneCharacterOffCountsAndTinOnlyBySubstitution() {
        // Design chat 3 Dec 11:50: full edit distance 1 for SSN and Soc; TIN only by a changed letter.
        assertTrue(WideNet.near("securlty", "security"));
        assertTrue(WideNet.near("socia", "social"));
        assertTrue(WideNet.near("ssm", "ssn"));
        assertTrue(WideNet.near("sn", "ssn"), "a lost letter");
        assertTrue(WideNet.near("sssn", "ssn"), "a doubled letter");
        assertTrue(WideNet.near("issn", "ssn"), "a ruling line read as I in front of the word");
        assertTrue(WideNet.near("sc", "soc"));
        assertTrue(WideNet.near("tln", "tin"));
        assertFalse(WideNet.near("in", "tin"));
        assertFalse(WideNet.near("itin", "tin"));
        assertFalse(WideNet.near("s", "ssn"));
        assertFalse(WideNet.near("secretary", "security"));
    }

    @Test
    void anSsnShapeNextToSnOrScIsHeld() {
        for (String word : new String[] {"SN", "Sc"}) {
            PageText page = new Page().row(0.20, word, 0.08, MADE_UP_SSN, 0.13).build();
            List<Finding> held = run(page, List.of(), policy(true, EntityType.SSN));
            assertEquals(1, held.size(), word);
            assertEquals(FindingPlacement.SHAPE_NEAR_KIND_WORD, held.get(0).placement().reason());
        }
    }

    @Test
    void anSsnShapeNextToInIsNotHeld() {
        PageText page = new Page().row(0.20, "Paid", 0.08, "in", 0.12, MADE_UP_SSN, 0.15).build();
        assertEquals(0, run(page, List.of(), policy(true, EntityType.SSN)).size());
    }

    @Test
    void task0188ANineHundredValueIsHeldAsAnItinOnlyWithItinOn() {
        // Owner 3 Dec 15:25: a 9xx value is an ITIN, never an SSN; it follows the ITIN switch only.
        PageText page = new Page().row(0.20, "SSN", 0.08, "912-78-1234", 0.13).build();
        assertEquals(0, run(page, List.of(), policy(true, EntityType.SSN)).size(), "ITIN off: visible, not held");
        List<Finding> held = run(page, List.of(), policy(true, EntityType.SSN, EntityType.ITIN));
        assertEquals(1, held.size());
        assertEquals(EntityType.ITIN, held.get(0).entityType());
        assertEquals(FindingPlacement.SHAPE_NEAR_KIND_WORD, held.get(0).placement().reason());
        PageText itinWord = new Page().row(0.20, "ITIN", 0.08, "912-78-1234", 0.13).build();
        assertEquals(EntityType.ITIN, run(itinWord, List.of(), policy(true, EntityType.ITIN)).get(0).entityType());
        PageText reference = new Page().row(0.20, "SSN", 0.04, "Reference", 0.08, "912-78-1234", 0.16).build();
        assertEquals(0, run(reference, List.of(), policy(true, EntityType.SSN, EntityType.ITIN)).size(),
                "a rule-out label owns it");
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    private List<Finding> run(PageText page, List<SensitiveDataDetectionPort.DetectedEntity> hits,
                              TenantRedactionPolicy policy) {
        TextExtractionPort reading = (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(page),
                page.text().length(), true);
        SensitiveDataDetectionPort rules = pages -> new SensitiveDataDetectionPort.DetectionOutput(hits);
        return new FinalPatternCheck(reading, rules).run(tenant, document, policy, () -> InputStream.nullInputStream(),
                List.of(), new ArrayList<>(), List.of(), Set.of(), List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING,
                null).pagesToCheck();
    }

    private TenantRedactionPolicy policy(boolean lastFour, EntityType... kinds) {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.DATE_OF_BIRTH, kinds), 0.80,
                ReviewMode.UNCERTAIN_ONLY, lastFour, Instant.now());
    }

    /** A page of the finished file built row by row: word, left, word, left, … at the row's top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page row(double top, Object... wordsAndLefts) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < wordsAndLefts.length; i += 2) {
                String word = (String) wordsAndLefts[i];
                double left = (Double) wordsAndLefts[i + 1];
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(word);
                double width = i + 3 < wordsAndLefts.length
                        ? Math.min(0.0075 * word.length(), (Double) wordsAndLefts[i + 3] - left - 0.004)
                        : 0.0075 * word.length();
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.95));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, TextExtractionPort.ExtractionSource.OCR, 0.9);
        }
    }
}
