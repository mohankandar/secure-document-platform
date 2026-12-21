package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingStatus;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0165 (E5, D9): the final check reads the redacted copy with the same own-label rule as detection (0162's reader)
 * and holds each value still readable as itself: its kind, its box and the reason a person decides. Fake values; the
 * texts copy how the v6b generator prints them. Assertions name kinds and reason codes only, never a value.
 */
class FinalCheck0165Test {
    // Made up for these tests (an ascending-digit pattern, not a real number).
    private static final String MADE_UP_SSN = "234-56-7891";

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    // ------------------------------------------------------------------- v6b: what went out, each must hold (DET-22)

    @Test
    void aWrittenOutDateOfBirthAndALabelledLastFourAreHeldWithTheirBoxes() {
        // v6b credit authorization: "born <Month D, YYYY>" and "Social Security number ending in <four>" (0160 F6, F7).
        List<Finding> held = check("I, Dana Ruiz, born December 9, 1989, Social Security number ending in 7891,\n"
                + "authorize Acme Lending to obtain my consumer report in connection with Loan 4410.", policy(true));
        assertHeld(held, EntityType.DATE_OF_BIRTH);
        assertHeld(held, EntityType.SSN);
        assertEquals(2, held.size(), kinds(held));
    }

    @Test
    void aMaskedSsnWithItsLastFourShownIsHeldWhenTheEntityTreatsLastFoursAsSensitive() {
        // v6b addendum and pay stub: "XXX-XX-<four>" after its SSN label (0160 F7; E4).
        assertHeld(check("Owner Social Security Number on file (last four only): XXX-XX-7891. No other identifiers.",
                policy(true)), EntityType.SSN);
        assertHeld(check("Employee  Dana Ruiz   Employee ID E482019\nSSN XXX-XX-7891   Pay Date 11/06/2026",
                policy(true)), EntityType.SSN);
        // The entity's switch off: the last four is no value (as in detection).
        assertEquals("[]", kinds(check("SSN XXX-XX-7891   Pay Date 11/06/2026", policy(false))));
    }

    @Test
    void aPassportsDateOfBirthAndItsMrzDateAreHeld() {
        // v6b passport data page read by OCR: the printed date under its label, and the MRZ line's YYMMDD (0160 F8).
        List<Finding> printed = check("Date of birth\n09 DEC 1989\nSex F", policy(true));
        assertHeld(printed, EntityType.DATE_OF_BIRTH);
        List<Finding> mrz = check("P<USARUIZ<<DANA<M<<<<<<<<<<<<<<<<<<<<<<<<<<<<\n"
                + "512345678" + "4" + "USA" + "891209" + "7" + "F" + "340511" + "3" + "<".repeat(14) + "<" + "0",
                policy(true));
        assertHeld(mrz, EntityType.DATE_OF_BIRTH);
    }

    @Test
    void aLabelledValueTheRuleWouldCoverIsLeftReadableAndOneItWouldSendToAPersonKeepsItsReason() {
        Finding ssn = only(check("SSN " + MADE_UP_SSN, policy(true)));
        assertEquals(FindingPlacement.LEFT_READABLE, ssn.placement().reason());
        assertNotNull(ssn.placement().labelWords());
        // A strong shape with no label: a person decides, with the rule's own reason (D3).
        Finding bare = only(check("Reference list\n" + MADE_UP_SSN, policy(true)));
        assertEquals("STRONG_SHAPE_NO_LABEL", bare.placement().reason());
    }

    @Test
    void aHeldValueWaitsForAPersonAsAFindingOfItsKindWithABoxAndNoTextSpan() {
        Finding ssn = only(check("SSN " + MADE_UP_SSN, policy(true)));
        assertEquals(FindingStatus.DETECTED, ssn.status());
        assertTrue(ssn.location().hasBoundingBox());
        // No span: the redaction verification never reads a value for it from the original.
        assertEquals(ssn.location().startOffset(), ssn.location().endOffset());
        assertEquals(FinalPatternCheck.SOURCE, ssn.detectorSource().detectorName());
        assertEquals("SSN", ssn.detectorSource().version());
    }

    @Test
    void withoutWordPlacesThePageIsHeldAsAPageToCheck() {
        Finding page = only(check("SSN " + MADE_UP_SSN, policy(true), false));
        assertEquals(EntityType.UNREAD_PAGE, page.entityType());
        assertEquals(List.of("SSN"), FinalPatternCheck.kindsOf(page));
    }

    // --------------------------------------------------------------------- v6: false alarms, none may hold (F2)

    @Test
    void valuesWithoutTheirOwnLabelAndWeakShapesRaiseNothing() {
        // v6 held pages on a 0.70 guess: an unlabelled date, an account-like number, a licence-like code, three digits
        // near a card. Weak shapes with no own label are dropped (D3).
        assertEquals("[]", kinds(check("Effective 11/06/2026   Pay Date 10/28/2026\nAdvice # 482019374   Batch 7731\n"
                + "Form W-4 2026   Unit 4B12\nTotal due 612", policy(true))));
        // Labels of something else rule the number out (D4).
        assertEquals("[]", kinds(check("Confirmation No. 4410098765\nTrace 021000021000\nLoan # 7731", policy(true))));
    }

    @Test
    void anExpiryDateAndAMaskedCardRaiseNothingAndALabelledRoutingNumberThatFailsItsChecksumGoesToAPerson() {
        // Was task 0131's final-check gate (FinalCheckFormat0131Test); the rule reader decides it now.
        assertEquals("[]", kinds(check("EXP 12/05/2031\nCard XXXXXXXXXXXX1005", policy(true))));
        // D1: its own label, but not a valid shape: a person decides, as in detection (0131 dropped it here).
        assertEquals("[BANK_ROUTING_NUMBER/SHAPE_NOT_VALID]", kinds(check("Routing 123456789", policy(true))));
    }

    // ------------------------------------------------------------------------------------------------ DET-23

    @Test
    void aLabelWithNoValueAndAValueAlreadyCoveredRaiseNothing() {
        // The redacted copy: the value under its box is gone from the text; the label stays.
        assertEquals("[]", kinds(check("Social Security No.\nDate of birth\nAccount number", policy(true))));
        assertEquals("[]", kinds(check("SSN   Date of birth   Account no.", policy(true))));
    }

    // ------------------------------------------------------------------------------------------------ DET-27

    @Test
    void aValueWhoseTextIsStillUnderItsBoxIsHeld() {
        // The box was painted but the text under it was not removed: whoever selects or copies the text reads it.
        String text = "SSN " + MADE_UP_SSN;
        List<RedactionTarget> painted = List.of(RedactionTarget.of(1, 0.08, 0.04, 0.12, 0.04));
        assertHeld(new FinalPatternCheck(reading(text, true), new LocalRuleBasedDetectionAdapter())
                .run(tenant, document, policy(true), InputStream::nullInputStream, painted, List.of(), List.of(), Set.of(),
                        List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null).pagesToCheck(), EntityType.SSN);
    }

    // ------------------------------------------------------------------------------------------------ the rest

    @Test
    void aKindTheEntityTurnedOffAndTheCasesOwnNumberRaiseNothing() {
        TenantRedactionPolicy noDob = new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
        assertEquals("[]", kinds(check("Date of birth 04/05/1961", noDob)));
        FinalPatternCheck own = new FinalPatternCheck(reading("Account number 4410098765", true),
                new LocalRuleBasedDetectionAdapter()).withOwnCaseValues((t, d) -> Set.of("4410098765"));
        assertTrue(own.run(tenant, document, policy(true), InputStream::nullInputStream, List.of(), List.of(),
                List.of(), Set.of(), List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null).pagesToCheck().isEmpty());
    }

    @Test
    void beforeReviewAValueAtThePlaceOfAWaitingFindingOfItsKindIsThatFinding() {
        List<Finding> first = check("SSN " + MADE_UP_SSN, policy(true));
        FinalPatternCheck.Result again = new FinalPatternCheck(reading("SSN " + MADE_UP_SSN, true),
                new LocalRuleBasedDetectionAdapter()).run(tenant, document, policy(true), InputStream::nullInputStream,
                List.of(), List.of(), List.of(), Set.of(), first, FinalPatternCheck.Moment.BEFORE_REVIEW, null);
        assertTrue(again.pagesToCheck().isEmpty());
    }

    // ------------------------------------------------------------------------------------------------ wiring

    private List<Finding> check(String text, TenantRedactionPolicy policy) {
        return check(text, policy, true);
    }

    private List<Finding> check(String text, TenantRedactionPolicy policy, boolean places) {
        return new FinalPatternCheck(reading(text, places), new LocalRuleBasedDetectionAdapter())
                .run(tenant, document, policy, InputStream::nullInputStream, List.of(), List.of(), List.of(), Set.of(),
                        List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null).pagesToCheck();
    }

    /** One native-text page; with {@code places}, a span per word, so held values get boxes as in a real PDF. */
    private static TextExtractionPort reading(String text, boolean places) {
        List<TextSpan> spans = new ArrayList<>();
        if (places) {
            String[] lines = text.split("\n", -1);
            int offset = 0;
            for (int line = 0; line < lines.length; line++) {
                Matcher word = Pattern.compile("\\S+").matcher(lines[line]);
                while (word.find()) {
                    spans.add(new TextSpan(offset + word.start(), offset + word.end(), 0.05 + word.start() * 0.01,
                            0.05 + line * 0.04, (word.end() - word.start()) * 0.01, 0.03, 1.0));
                }
                offset += lines[line].length() + 1;
            }
        }
        PageText page = new PageText(1, 612, 792, text, spans, TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0);
        return (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(page), text.length(), true);
    }

    private TenantRedactionPolicy policy(boolean lastFours) {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ROUTING_NUMBER, EntityType.BANK_ACCOUNT_NUMBER,
                EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY,
                lastFours, Instant.now());
    }

    private static void assertHeld(List<Finding> held, EntityType kind) {
        Finding finding = held.stream().filter(f -> f.entityType() == kind).findFirst().orElse(null);
        assertNotNull(finding, "held: " + kinds(held));
        assertTrue(finding.location().hasBoundingBox(), "a held value has its box");
        assertNotNull(finding.placement(), "a held value has its placement");
        assertNotNull(finding.placement().reason(), "a held value names its reason");
    }

    private static Finding only(List<Finding> held) {
        assertEquals(1, held.size(), kinds(held));
        return held.get(0);
    }

    /** Kinds and reasons only. */
    private static String kinds(List<Finding> held) {
        return held.stream().map(f -> f.entityType() + "/" + (f.placement() == null ? null : f.placement().reason()))
                .toList().toString();
    }
}
