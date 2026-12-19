package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.Outcome.Decision;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0188 (owner 3 Dec 09:44: 0 over-redaction; owner 3 Dec 15:25: an ITIN is never an SSN). The v6d benchmark's
 * over-redactions as unit cases: an ITIN with ITIN off covered as an SSN (v6d-28 URLA, "SSN (or ITIN)") or held as one
 * (v6d-16), on every path; a card's document discriminator read as "SDD" taken for a licence (v6d-19). Made-up values.
 */
class Task0188NoOverRedactionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final Set<EntityType> ITIN_OFF = EnumSet.of(EntityType.SSN, EntityType.DRIVERS_LICENSE_NUMBER);
    private static final Set<EntityType> ITIN_ON = EnumSet.of(EntityType.SSN, EntityType.DRIVERS_LICENSE_NUMBER,
            EntityType.ITIN);

    // ------------------------------------------------------------------------------------------- item 1: the value

    @Test
    void aNineHundredValueIsAnItinWhateverItWasProposedAs() {
        assertEquals(EntityType.ITIN, OwnLabelRule.kindOfValue(EntityType.SSN, "989-94-3506"));
        assertEquals(EntityType.ITIN, OwnLabelRule.kindOfValue(EntityType.SSN, "989943506"));
        assertEquals(EntityType.ITIN, OwnLabelRule.kindOfValue(EntityType.SSN, "SSN (or ITIN): 989-94-3506"));
        assertEquals(EntityType.ITIN, OwnLabelRule.kindOfValue(EntityType.DRIVERS_LICENSE_NUMBER, "998-81-3811"));
        assertEquals(EntityType.ITIN, OwnLabelRule.kindOfValue(EntityType.BANK_ACCOUNT_NUMBER, "998 81 3811"));
        // Not an SSN's layout, or not 9xx, or another number beside it: as proposed.
        assertEquals(EntityType.DRIVERS_LICENSE_NUMBER,
                OwnLabelRule.kindOfValue(EntityType.DRIVERS_LICENSE_NUMBER, "998813811"));
        assertEquals(EntityType.DRIVERS_LICENSE_NUMBER,
                OwnLabelRule.kindOfValue(EntityType.DRIVERS_LICENSE_NUMBER, "278 155 694"));
        assertEquals(EntityType.SSN, OwnLabelRule.kindOfValue(EntityType.SSN, "264-31-6552"));
        assertEquals(EntityType.SSN, OwnLabelRule.kindOfValue(EntityType.SSN, "989-94-3506 and 264-31-6552"));
        assertEquals(EntityType.CREDIT_CARD_NUMBER, OwnLabelRule.kindOfValue(EntityType.CREDIT_CARD_NUMBER, "989-94-3506"));
    }

    @Test
    void aNineHundredValueHasNoSsnShapeAndAnItinShapeWhateverItsGroup() {
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.SSN, "989-94-3506", TODAY));
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.SSN, "998813811", TODAY));
        assertEquals(ValueShape.STRONG, OwnLabelRule.shapeOf(EntityType.ITIN, "989-94-3506", TODAY));
        assertEquals(ValueShape.STRONG, OwnLabelRule.shapeOf(EntityType.ITIN, "912-65-1234", TODAY), "any group");
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.ITIN, "998813811", TODAY));
        assertEquals(ValueShape.VALID, OwnLabelRule.shapeOf(EntityType.ITIN, "912-00-1234", TODAY), "never issued");
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.ITIN, "512-78-1234", TODAY));
        assertEquals(ValueShape.STRONG, OwnLabelRule.shapeOf(EntityType.SSN, "264-31-6552", TODAY));
    }

    // ------------------------------------------------------------------------------- item 1: the own-label rule

    @Test
    void theUrlasSsnOrItinFieldNeverCoversA9xxValueAsAnSsn() {
        String row = "SSN (or ITIN): 989-94-3506";
        assertEquals(Decision.DROP, proposal(EntityType.SSN, row, "989-94-3506").decision());
        assertEquals(Decision.COVER, proposal(EntityType.ITIN, row, "989-94-3506").decision(), "with ITIN on");
        assertEquals(Decision.COVER, proposal(EntityType.SSN, "SSN (or ITIN): 264-31-6552", "264-31-6552").decision());
    }

    @Test
    void anUnlabelledItinIsAPersonsAsAnSsnIsAndUnderAnotherLabelIsNothing() {
        var unlabelled = proposal(EntityType.ITIN, "Notes 998-81-3811", "998-81-3811");
        assertEquals(Decision.PERSON, unlabelled.decision());
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, unlabelled.reason());
        assertEquals(Decision.DROP, proposal(EntityType.ITIN, "Reference No. 912-78-1234", "912-78-1234").decision());
        assertEquals(Decision.DROP, proposal(EntityType.ITIN, "Loan # 912-78-1234", "912-78-1234").decision());
        // An SSN under a business label still goes to a person (owner 2026-11-30, option B).
        assertEquals(Decision.PERSON, proposal(EntityType.SSN, "Reference No. 412-55-7531", "412-55-7531").decision());
    }

    /**
     * R25-A3 never-again (C's look 23:02): routing number and EIN are no kinds any more, but their label words stay in the
     * language pack as other kinds' labels. A routing or employer number is never covered as an SSN or an account.
     */
    @Test
    void aRoutingNumberAndAnEinAreNeverCoveredAsAnSsnOrAnAccount() {
        for (EntityType kind : List.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER)) {
            for (String[] row : new String[][]{{"Routing Number 021000021", "021000021"},
                    {"EIN: 12-3456789", "12-3456789"}}) {
                // DROP, not only "not covered": without the label words an SSN-shaped value here would go to a person.
                assertEquals(Decision.DROP, proposal(kind, row[0], row[1]).decision(), kind + " under " + row[0]);
            }
        }
    }

    // -------------------------------------------------------------------------- item 1: every finding, any reader

    @Test
    void everyFindingOnANineHundredValueIsAnItinOrNothing() {
        String text = "SSN (or ITIN): 264-31-6552\nSSN (or ITIN): 989-94-3506\nDriver Lic: 998-81-3811\nDL: 278 155 694";
        PageText page = new PageText(1, 612, 792, text, List.of());
        List<DetectedEntity> found = List.of(at(text, "SSN", "264-31-6552"), at(text, "SSN", "989-94-3506"),
                at(text, "DRIVERS_LICENSE_NUMBER", "998-81-3811"), at(text, "DRIVERS_LICENSE_NUMBER", "278 155 694"));

        List<DetectedEntity> off = SensitiveDataDetectionService.ninesAreItins(found, Map.of(1, page), ITIN_OFF);
        assertEquals(List.of("SSN:264-31-6552", "DRIVERS_LICENSE_NUMBER:278 155 694"), names(text, off));

        List<DetectedEntity> on = SensitiveDataDetectionService.ninesAreItins(found, Map.of(1, page), ITIN_ON);
        assertEquals(List.of("SSN:264-31-6552", "ITIN:989-94-3506", "ITIN:998-81-3811",
                "DRIVERS_LICENSE_NUMBER:278 155 694"), names(text, on));
    }

    // ------------------------------------------------------------------------------- item 2: the vision path

    @Test
    void aVisionBoxOnANineHundredValueIsAnItinOrNothing() {
        PageText page = row("Driver", "Lic", "998-81-3811");
        BoundingBox box = boxOf(page, "998-81-3811");
        VisionPageResult.Item licence = new VisionPageResult.Item(Kind.GOVERNMENT_ID, box);
        assertNull(VisionFindings.typeOf(licence, box, page, ITIN_OFF), "ITIN off: no finding of any kind");
        assertEquals(EntityType.ITIN, VisionFindings.typeOf(licence, box, page, ITIN_ON));
        // The model's own characters decide when the page's words show none.
        VisionPageResult.Item ownWords = new VisionPageResult.Item(Kind.SSN, box, false, "989-94-3506", "SSN (or ITIN)");
        assertNull(VisionFindings.typeOf(ownWords, box, null, ITIN_OFF));
    }

    // ------------------------------------------------------------------------ item 4: the document discriminator

    @Test
    void aCardsDocumentDiscriminatorReadAsSddIsNeverALicence() {
        // v6d-19: the card's "5DD" read as "SDD"; the AI proposed the number after it as a licence.
        assertEquals(Decision.DROP,
                proposal(EntityType.DRIVERS_LICENSE_NUMBER, "SDD 8837692946.", "8837692946").decision());
        assertEquals(Decision.DROP,
                proposal(EntityType.DRIVERS_LICENSE_NUMBER, "5DD 8837692946", "8837692946").decision());
        // "S" before another word is no field code.
        assertEquals(Decision.PERSON,
                proposal(EntityType.DRIVERS_LICENSE_NUMBER, "Sample: 8837692946", "8837692946").decision());
    }

    // ------------------------------------------------------------- item 5: another kind's hold where it is covered

    @Test
    void aLicenceNumberCoveredAsALicenceIsNotAlsoOfferedAsAnAccountNumber() {
        // real-10: "Driver License 068562807" held as another kind too; the licence covers it.
        PageText page = row("Driver", "License", "068562807", "Phone", "(652)", "555-0119");
        String text = page.text();
        Map<Integer, PageText> pages = Map.of(1, page);
        DetectedEntity licence = at(text, "DRIVERS_LICENSE_NUMBER", "068562807");
        DetectedEntity other = held(text, "BANK_ACCOUNT_NUMBER", "068562807", "OTHER_LABEL_CLAIMS");
        assertEquals(List.of(licence), SensitiveDataDetectionService.notAnotherKindWhereCovered(List.of(licence, other),
                policy(ReviewMode.UNCERTAIN_ONLY), pages));
        // The score plays no part: a covering licence read with a low number still covers.
        DetectedEntity low = new DetectedEntity("DRIVERS_LICENSE_NUMBER", 1, licence.startOffset(), licence.endOffset(),
                0.70, "reader", "1");
        assertEquals(List.of(low), SensitiveDataDetectionService.notAnotherKindWhereCovered(List.of(low, other),
                policy(ReviewMode.UNCERTAIN_ONLY), pages));
    }

    @Test
    void theHoldStaysWhenTheOtherKindIsNotCoveredWithoutAPerson() {
        PageText page = row("Driver", "License", "068562807", "Phone", "(652)", "555-0119");
        String text = page.text();
        DetectedEntity licence = at(text, "DRIVERS_LICENSE_NUMBER", "068562807");
        DetectedEntity other = held(text, "BANK_ACCOUNT_NUMBER", "068562807", "OTHER_LABEL_CLAIMS");
        // A person decides the licence too.
        DetectedEntity licenceHeld = held(text, "DRIVERS_LICENSE_NUMBER", "068562807", "SHAPE_NOT_VALID");
        assertEquals(2, SensitiveDataDetectionService.notAnotherKindWhereCovered(List.of(licenceHeld, other),
                policy(ReviewMode.UNCERTAIN_ONLY), Map.of(1, page)).size());
        // No box to cover it: nothing is covered without a person, so the hold stays.
        PageText noPlaces = new PageText(1, 612, 792, text, List.of(), ExtractionSource.OCR, 0.9);
        assertEquals(2, SensitiveDataDetectionService.notAnotherKindWhereCovered(List.of(licence, other),
                policy(ReviewMode.UNCERTAIN_ONLY), Map.of(1, noPlaces)).size());
        // A review mode where a person sees everything covers nothing on its own.
        assertEquals(2, SensitiveDataDetectionService.notAnotherKindWhereCovered(List.of(licence, other),
                policy(ReviewMode.REVIEW_ALL), Map.of(1, page)).size());
        // Any other reason on the hold stays as it was.
        DetectedEntity strong = held(text, "BANK_ACCOUNT_NUMBER", "068562807", "STRONG_SHAPE_NO_LABEL");
        assertEquals(2, SensitiveDataDetectionService.notAnotherKindWhereCovered(List.of(licence, strong),
                policy(ReviewMode.UNCERTAIN_ONLY), Map.of(1, page)).size());
    }

    private static TenantRedactionPolicy policy(ReviewMode mode) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.BANK_ACCOUNT_NUMBER), 0.80, mode, true, Instant.now());
    }

    // ----------------------------------------------------------------------------------------------- helpers

    private static DetectedEntity held(String text, String kind, String value, String reason) {
        int start = text.indexOf(value);
        return new DetectedEntity(kind, 1, start, start + value.length(), 0.70, "own-label-rule", "1", reason, null);
    }

    private static com.securedoc.platform.application.detection.ownlabel.Outcome proposal(EntityType kind, String row,
                                                                                         String value) {
        int at = row.indexOf(value);
        return OwnLabelRule.evaluateProposal(kind, PageWords.fromText(row), ValuePlace.ofText(at, at + value.length()),
                TODAY);
    }

    /** One OCR row of words, left to right. */
    private static PageText row(String... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new java.util.ArrayList<>();
        double left = 0.10;
        for (String word : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            double width = 0.0075 * word.length();
            spans.add(new TextSpan(start, text.length(), left, 0.30, width, 0.012, 0.95));
            left += width + 0.01;
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    /** The box of one word of the row, a little larger. */
    private static BoundingBox boxOf(PageText page, String word) {
        int start = page.text().indexOf(word);
        TextSpan span = page.spans().stream().filter(t -> t.startOffset() == start).findFirst().orElseThrow();
        return new BoundingBox(span.left() - 0.002, span.top() - 0.002, span.width() + 0.004, span.height() + 0.004);
    }

    private static DetectedEntity at(String text, String kind, String value) {
        int start = text.indexOf(value);
        return new DetectedEntity(kind, 1, start, start + value.length(), 0.95, "reader", "1");
    }

    private static List<String> names(String text, List<DetectedEntity> found) {
        return found.stream().map(e -> e.entityType() + ":" + text.substring(e.startOffset(), e.endOffset())).toList();
    }
}
