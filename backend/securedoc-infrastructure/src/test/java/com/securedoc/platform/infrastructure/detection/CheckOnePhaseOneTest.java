package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.settings.DetectionSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Check 1 phase 1 (design {@code docs/work/check1-phase1-design.md}; design chat 15 Dec 08:24, C's 08:04 and 08:20 musts):
 * the label grammar and the misread table, through the rules' reader on a page read with word places. Both act only in
 * the find step ({@link OwnLabelRule#inFindStep}); everywhere else, the final check included, today's reading applies.
 * Made-up values.
 */
class CheckOnePhaseOneTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    @AfterEach
    void reset() {
        OwnLabelRule.labelGrammar(false);
        OwnLabelRule.labelGrammarModifierAside(false);
        OwnLabelRule.labelMisreadTable(false);
        OwnLabelRule.labelPhraseHead(false);
        PageWords.labelHashMisread(false);
    }

    private static final String ACCOUNT = "BANK_ACCOUNT_NUMBER";

    // --- the scope (C's must 08:20) -----------------------------------------------------------------------------------

    @Test
    void withNoFindStepTheSwitchesChangeNothingAsInTheFinalCheck() {
        List<String> pages = List.of("2047118273 Account Ref.", "Account Ref.\n31004215566", "SSNE 412-55-7531",
                "DDB 01/15/1980");
        List<String> off = pages.stream().map(t -> found(t, ACCOUNT) + found(t, "SSN") + found(t, "DATE_OF_BIRTH")).toList();
        OwnLabelRule.labelGrammar(true);
        OwnLabelRule.labelGrammarModifierAside(true);
        OwnLabelRule.labelMisreadTable(true);
        // The rules' reader called outside the find step, as the final check and the second check call it.
        assertEquals(off, pages.stream().map(t -> found(t, ACCOUNT) + found(t, "SSN") + found(t, "DATE_OF_BIRTH")).toList());
    }

    /** C's look 09:10: the final check's scope (withCovers) inside a find step still reads labels as today. */
    @Test
    void theFinalChecksScopeInsideAFindStepReadsAsToday() {
        String text = "2047118273 Account Ref.";
        String off = found(text, ACCOUNT);
        OwnLabelRule.labelGrammar(true);
        String nested = OwnLabelRule.inFindStep(() -> OwnLabelRule.withCovers(List.of(), () -> found(text, ACCOUNT)));
        assertEquals(off, nested, "inside withCovers: today's reading");
        // and the find step is back after it
        String after = OwnLabelRule.inFindStep(() -> {
            OwnLabelRule.withCovers(List.of(), () -> found(text, ACCOUNT));
            return found(text, ACCOUNT);
        });
        assertEquals("", after, "the find step's grammar after the nested final check");
    }

    /**
     * C's look 10:00 (work10e run 1, ts1w-58): label-grammar with label-phrase-head off left the final check without
     * a17's phrase head. That profile is refused at start; the other three start.
     */
    @Test
    void labelGrammarWithoutPhraseHeadIsRefusedAtStart() {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> DetectionSettings.requireCheckOneProfile(true, false));
        assertTrue(refused.getMessage().contains("labelGrammar=on labelPhraseHead=off is invalid"), refused.getMessage());
        assertDoesNotThrow(() -> DetectionSettings.requireCheckOneProfile(true, true));
        assertDoesNotThrow(() -> DetectionSettings.requireCheckOneProfile(false, false));
        assertDoesNotThrow(() -> DetectionSettings.requireCheckOneProfile(false, true));
    }

    // --- label grammar ------------------------------------------------------------------------------------------------

    /** B's phase 0, ts1w-57 -07: "Account Ref." after an invoice number made it a covered bank account. */
    @Test
    void anAccountRefAfterTheValueIsAReference() {
        String text = "2047118273 Account Ref.";
        String off = found(text, ACCOUNT);
        assertEquals("BANK_ACCOUNT_NUMBER=2047118273@0.95", off, "today: 'Account' after it covers it");
        OwnLabelRule.labelGrammar(true);
        assertEquals("", inFindStep(text, ACCOUNT));
    }

    @Test
    void anAccountRefOverTheValueIsAReferenceAsA17Had() {
        String text = "Account Ref.\n31004215566";
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", found(text, ACCOUNT), "today: two labels, a person");
        OwnLabelRule.labelGrammar(true);
        assertEquals("", inFindStep(text, ACCOUNT));
    }

    /** Row 2 (C's should 1): a rule-out word set aside before an own head only with its own switch. */
    @Test
    void aRuleOutWordBeforeAnOwnHeadIsSetAsideOnlyWithRowTwo() {
        String text = "Ref Account\n31004215566";
        OwnLabelRule.labelGrammar(true);
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", inFindStep(text, ACCOUNT), "row 2 off: a person, as today");
        OwnLabelRule.labelGrammarModifierAside(true);
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.95", inFindStep(text, ACCOUNT));
    }

    /** C's must (c): a modifier that is a label on its own makes two fields; both labels stand. */
    @Test
    void twoFieldsOnOneRowKeepTodaysPerson() {
        for (String text : List.of("Account number Member number\n31004215566", "Account  Ref.\n31004215566",
                "Account / Ref\n31004215566", "Account\nRef\n31004215566")) {
            String off = found(text, ACCOUNT);
            OwnLabelRule.labelGrammar(true);
            OwnLabelRule.labelGrammarModifierAside(true);
            assertEquals(off, inFindStep(text, ACCOUNT), text);
            reset();
        }
    }

    /** C's slash must, both ways: an own alternative next to a rule-out keeps both. */
    @Test
    void aSlashIsAlternativesInBothOrders() {
        for (String text : List.of("Account / Contract\n31004215566", "Contract / Account\n31004215566")) {
            String off = found(text, ACCOUNT);
            OwnLabelRule.labelGrammar(true);
            OwnLabelRule.labelGrammarModifierAside(true);
            assertEquals(off, inFindStep(text, ACCOUNT), text);
            reset();
        }
    }

    /** a17's guards: a checked card is never freed; a head of another sensitive kind frees nothing. */
    @Test
    void aCheckedCardAndAnotherSensitiveHeadAreNeverFreed() {
        for (String[] c : List.of(new String[] {"Card Ref\n4111 1111 1111 1111", "CREDIT_CARD_NUMBER"},
                new String[] {"Routing Account\n021000021", "BANK_ROUTING_NUMBER"},
                new String[] {"Routing Account\n021000021", ACCOUNT})) {
            String off = found(c[0], c[1]);
            OwnLabelRule.labelGrammar(true);
            assertEquals(off, inFindStep(c[0], c[1]), c[0]);
            reset();
        }
    }

    /** SSN option B (30 Nov): an issued-range SSN under a rule-out head still goes to a person, never dropped. */
    @Test
    void anSsnUnderARuleOutHeadStaysWithAPerson() {
        String text = "SSN Ref\n412-55-7531";
        OwnLabelRule.labelGrammar(true);
        assertEquals("SSN=412-55-7531@0.7", inFindStep(text, "SSN"));
    }

    /** C's minor (ts1w-51): a pack phrase in brackets before its value stays a label. */
    @Test
    void aPhraseInBracketsBeforeItsValueStaysALabel() {
        String text = "(Card Verification Value) 123";
        String off = found(text, "CVV");
        OwnLabelRule.labelGrammar(true);
        OwnLabelRule.labelMisreadTable(true);
        assertEquals(off, inFindStep(text, "CVV"));
    }

    @Test
    void aPageWithoutWordPlacesKeepsTodaysReading() {
        String text = "Account Ref.\n31004215566";
        String off = foundNoPlaces(text, ACCOUNT);
        OwnLabelRule.labelGrammar(true);
        assertEquals(off, OwnLabelRule.inFindStep(() -> foundNoPlaces(text, ACCOUNT)));
    }

    // --- misread table ------------------------------------------------------------------------------------------------

    @Test
    void aMisreadShortLabelRightBeforeTheValueLabelsIt() {
        for (String[] c : List.of(new String[] {"SSNE 412-55-7531", "SSN", "SSN=412-55-7531"},
                new String[] {"SSNI: 412-55-7531", "SSN", "SSN=412-55-7531"},
                new String[] {"DDB 01/15/1980", "DATE_OF_BIRTH", "DATE_OF_BIRTH=01/15/1980"},
                new String[] {"Driver's LICH D1234567", "DRIVERS_LICENSE_NUMBER", "DRIVERS_LICENSE_NUMBER=D1234567"})) {
            String off = found(c[0], c[1]);
            OwnLabelRule.labelMisreadTable(true);
            String on = inFindStep(c[0], c[1]);
            assertEquals(c[2] + "@0.95", on, c[0] + " (switch off: " + off + ")");
            reset();
        }
    }

    /** C's musts: never from the line above, never past another word, one change per word only. */
    @Test
    void aMisreadCountsOnlyDirectlyBeforeTheValueAndOnlyOnce() {
        for (String[] c : List.of(new String[] {"Co-Owner SSNE\n412-55-7531", "SSN"},
                new String[] {"SSNE Kenji 412-55-7531", "SSN"},
                new String[] {"S5NE 412-55-7531", "SSN"},
                new String[] {"D0BH 01/15/1980", "DATE_OF_BIRTH"},
                new String[] {"PINE 4471", "PIN"})) {
            String off = found(c[0], c[1]);
            OwnLabelRule.labelMisreadTable(true);
            assertEquals(off, inFindStep(c[0], c[1]), c[0]);
            reset();
        }
    }

    /** A misread label never covers on its own: it is decided exactly as the exact label, shape check included. */
    @Test
    void aMisreadLabelIsDecidedAsTheExactLabel() {
        for (String value : List.of("412-55-7531", "000-55-7531", "412-55-753", "912-70-1234")) {
            String exact = found("SSN " + value, "SSN");
            OwnLabelRule.labelMisreadTable(true);
            assertEquals(exact, inFindStep("SSNE " + value, "SSN").replace("SSNE ", "SSN "), value);
            reset();
        }
    }

    /** The table replaces label-hash-misread in the find step; its glued "NO" split stays. */
    @Test
    void theTableReplacesTheHashMisreadAndKeepsTheGluedNo() {
        PageWords.labelHashMisread(true);
        OwnLabelRule.labelMisreadTable(true);
        assertEquals("SSN=412-55-7531@0.95", inFindStep("SSNNO 412-55-7531", "SSN"));
        // label-hash-misread read "SSNE" on the line above; the table does not.
        assertEquals("SSN=412-55-7531@0.7", inFindStep("Co-Owner SSNE\n412-55-7531", "SSN"));
    }

    // --- helpers ------------------------------------------------------------------------------------------------------

    private String inFindStep(String text, String kind) {
        return OwnLabelRule.inFindStep(() -> found(text, kind));
    }

    /** The page with each word at its own place on its line, as CheckOneLabelCausesTest's. */
    private String found(String text, String kind) {
        List<TextSpan> spans = new ArrayList<>();
        double top = 0.10;
        double left = 0.08;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\n') {
                top += 0.03;
                left = 0.08;
                i++;
                continue;
            }
            if (c == ' ') {
                // A second space in a row is a column gap (0.02 of the page); one space keeps the words' spacing.
                if (i == 0 || text.charAt(i - 1) == ' ' || text.charAt(i - 1) == '\n') left += 0.02;
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && text.charAt(i) != ' ' && text.charAt(i) != '\n') i++;
            double width = 0.0075 * (i - start) + 0.004;
            spans.add(new TextSpan(start, i, left, top, width, 0.0139, 0.95));
            left += width + 0.006;
        }
        return listed(rules.detect(List.of(new PageInput(1, text, spans))).entities(), text, kind);
    }

    private String foundNoPlaces(String text, String kind) {
        return listed(rules.detect(List.of(new PageInput(1, text, List.of()))).entities(), text, kind);
    }

    private static String listed(List<DetectedEntity> entities, String text, String kind) {
        StringBuilder all = new StringBuilder();
        for (DetectedEntity e : entities) {
            if (!kind.equals(e.entityType())) continue;
            if (!all.isEmpty()) all.append(' ');
            all.append(e.entityType()).append('=').append(text, e.startOffset(), e.endOffset())
                    .append('@').append(e.confidence());
        }
        return all.toString();
    }
}
