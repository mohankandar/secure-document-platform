package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Check 1 phase 1 (design {@code docs/work/check1-phase1-design.md}; design chat 15 Dec 08:24, C's 08:04 and 08:20 musts):
 * the label grammar, through the rules' reader on a page read with word places. It acts only in the find step
 * ({@link OwnLabelRule#inFindStep}); everywhere else, the final check included, labels are read by their phrase head.
 * Made-up values.
 */
class CheckOnePhaseOneTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private static final String ACCOUNT = "BANK_ACCOUNT_NUMBER";

    // --- the scope (C's must 08:20) -----------------------------------------------------------------------------------

    /**
     * Outside the find step (the final check and the second check), labels are read without the grammar but with the
     * phrase head: "Account Ref." over a reference frees it there too.
     */
    @Test
    void outsideTheFindStepThePhraseHeadStillFreesAReference() {
        assertEquals("", found("Account Ref.\n31004215566", ACCOUNT));
        // Without the grammar a label after the value still claims it, and the misread SSN label still labels the SSN.
        assertEquals("BANK_ACCOUNT_NUMBER=2047118273@0.95", found("2047118273 Account Ref.", ACCOUNT));
        assertEquals("SSN=412-55-7531@0.95", found("SSNE 412-55-7531", "SSN"));
    }

    /** The final check's scope (withCovers) inside a find step reads labels as outside it. */
    @Test
    void theFinalChecksScopeInsideAFindStepReadsAsOutsideIt() {
        String text = "2047118273 Account Ref.";
        String outside = found(text, ACCOUNT);
        String nested = OwnLabelRule.inFindStep(() -> OwnLabelRule.withCovers(List.of(), () -> found(text, ACCOUNT)));
        assertEquals(outside, nested, "inside withCovers: read as outside the find step");
        // and the find step is back after it
        String after = OwnLabelRule.inFindStep(() -> {
            OwnLabelRule.withCovers(List.of(), () -> found(text, ACCOUNT));
            return found(text, ACCOUNT);
        });
        assertEquals("", after, "the find step's grammar after the nested final check");
    }

    // --- label grammar ------------------------------------------------------------------------------------------------

    /** B's phase 0, ts1w-57 -07: "Account Ref." after an invoice number made it a covered bank account. */
    @Test
    void anAccountRefAfterTheValueIsAReference() {
        String text = "2047118273 Account Ref.";
        assertEquals("", inFindStep(text, ACCOUNT));
    }

    @Test
    void anAccountRefOverTheValueIsAReferenceAsA17Had() {
        String text = "Account Ref.\n31004215566";
        assertEquals("", inFindStep(text, ACCOUNT));
    }

    /** A rule-out word before an own head ("Ref Account") is not set aside in the find step: a person decides. */
    @Test
    void aRuleOutWordBeforeAnOwnHeadKeepsAPerson() {
        String text = "Ref Account\n31004215566";
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", inFindStep(text, ACCOUNT));
    }

    /**
     * A modifier that is a label on its own makes two fields, so the grammar never joins them into one
     * phrase. Each case reads as the label nearest the value says.
     */
    @Test
    void twoFieldsAreNeverJoinedIntoOnePhrase() {
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.95", inFindStep("Account number Member number\n31004215566", ACCOUNT),
                "the own field's label heads the value");
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", inFindStep("Account  Ref.\n31004215566", ACCOUNT),
                "two columns: two labels, a person");
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", inFindStep("Account / Ref\n31004215566", ACCOUNT),
                "alternatives: two labels, a person");
        assertEquals("", inFindStep("Account\nRef\n31004215566", ACCOUNT), "the reference right above labels it");
    }

    /** C's slash must, both ways: an own alternative next to a rule-out keeps both. */
    @Test
    void aSlashIsAlternativesInBothOrders() {
        for (String text : List.of("Account / Contract\n31004215566", "Contract / Account\n31004215566")) {
            String outside = found(text, ACCOUNT);
            assertEquals(outside, inFindStep(text, ACCOUNT), text);
        }
    }

    /** a17's guards: a checked card is never freed; a head of another sensitive kind frees nothing. */
    @Test
    void aCheckedCardAndAnotherSensitiveHeadAreNeverFreed() {
        for (String[] c : List.of(new String[] {"Card Ref\n4111 1111 1111 1111", "CREDIT_CARD_NUMBER"},
                new String[] {"Routing Account\n021000021", "BANK_ROUTING_NUMBER"},
                new String[] {"Routing Account\n021000021", ACCOUNT})) {
            String outside = found(c[0], c[1]);
            assertEquals(outside, inFindStep(c[0], c[1]), c[0]);
        }
    }

    /** SSN option B (30 Nov): an issued-range SSN under a rule-out head still goes to a person, never dropped. */
    @Test
    void anSsnUnderARuleOutHeadStaysWithAPerson() {
        String text = "SSN Ref\n412-55-7531";
        assertEquals("SSN=412-55-7531@0.7", inFindStep(text, "SSN"));
    }

    /** C's minor (ts1w-51): a pack phrase in brackets before its value stays a label. */
    @Test
    void aPhraseInBracketsBeforeItsValueStaysALabel() {
        String text = "(Card Verification Value) 123";
        String outside = found(text, "CVV");
        assertEquals(outside, inFindStep(text, "CVV"));
    }

    @Test
    void aPageWithoutWordPlacesHasNoGrammarInTheFindStep() {
        String text = "Account Ref.\n31004215566";
        // The grammar needs word places; without them the find step keeps two labels' person, the stricter outcome.
        assertEquals("BANK_ACCOUNT_NUMBER=31004215566@0.7", OwnLabelRule.inFindStep(() -> foundNoPlaces(text, ACCOUNT)));
        assertEquals("", foundNoPlaces(text, ACCOUNT), "outside the find step the phrase head frees the reference");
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
