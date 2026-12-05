package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingPlacement.How;
import com.securedoc.platform.domain.finding.FindingPlacement.Method;
import com.securedoc.platform.domain.finding.FindingPlacement.Reader;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0064: vision findings, and their merging with the text path's by place. No value anywhere. */
class VisionFindingsTest {
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v2", "d".repeat(64));
    private static final AiModel TEXT = new AiModel("text:1", "text-1", "e".repeat(64));

    @Test
    void theSamePlaceIsOneFindingThatCoversBothBoxes() {
        Candidate text = text(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02), 0.82);
        Candidate vision = vision(EntityType.SSN, box(0.11, 0.195, 0.22, 0.03));
        List<Candidate> merged = VisionFindings.merge(List.of(text), List.of(vision));
        assertEquals(1, merged.size());
        Candidate one = merged.get(0);
        BoundingBox b = one.location().boundingBox();
        assertTrue(b.left() <= 0.10 && b.top() <= 0.195 && b.left() + b.width() >= 0.329
                && b.top() + b.height() >= 0.2249, "the box covers both");
        assertEquals(5, one.location().startOffset(), "the text place is kept (the final check reads the value there)");
        assertEquals(0.87, one.confidence(), 1e-9, "two independent paths agree");
        assertEquals(Set.of(DetectionPath.TEXT, DetectionPath.VISION), one.origin().paths());
        assertEquals(List.of(TEXT, VISION), one.origin().models());
    }

    @Test
    void differentPlacesPagesAndKindsStayTheirOwnFindings() {
        Candidate text = text(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02), 0.82);
        assertEquals(2, VisionFindings.merge(List.of(text),
                List.of(vision(EntityType.SSN, box(0.10, 0.40, 0.20, 0.02)))).size());
        assertEquals(2, VisionFindings.merge(List.of(text),
                List.of(vision(EntityType.DATE_OF_BIRTH, box(0.28, 0.20, 0.20, 0.02)))).size(), "touching, other kind");
        // Another kind at the very same place is one box: the text path's kind is kept, and a person decides it
        // (task 0163, E11).
        List<Candidate> same = VisionFindings.merge(List.of(text),
                List.of(vision(EntityType.DATE_OF_BIRTH, box(0.10, 0.20, 0.20, 0.02))));
        assertEquals(1, same.size());
        assertEquals(EntityType.SSN, same.get(0).type());
        assertEquals(0.82, same.get(0).confidence(), 1e-9, "another kind is not agreement");
        assertEquals(FindingPlacement.KINDS_DISAGREE, same.get(0).placement().reason());
    }

    @Test
    void aBoxOverHalfThePageNeverWidensAFindingThatIsRedactedWithoutAPerson() {
        Candidate text = text(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02), 0.99);
        List<Candidate> merged = VisionFindings.merge(List.of(text),
                List.of(vision(EntityType.SSN, box(0.0, 0.0, 1.0, 0.5))));
        assertEquals(2, merged.size());
        assertEquals(text, merged.get(0));
    }

    @Test
    void aFindingWithoutAPlaceIsNeverMergedAway() {
        Candidate unlocated = new Candidate(EntityType.SSN, FindingLocation.unlocated(1), 0.6,
                new DetectorSource("ai", "1"), FindingOrigin.NOT_RECORDED);
        assertEquals(2, VisionFindings.merge(List.of(unlocated),
                List.of(vision(EntityType.SSN, box(0.1, 0.1, 0.1, 0.1)))).size());
    }

    @Test
    void onlyTheEntitysKindsAreKeptAndAVisionOnlyFindingWaitsForAPersonAtTheDefaultThreshold() {
        VisionPageResult result = VisionPageResult.read(3, VISION, List.of(
                new VisionPageResult.Item(Kind.SSN, box(0.1, 0.1, 0.1, 0.02)),
                new VisionPageResult.Item(Kind.SIGNATURE, box(0.1, 0.8, 0.2, 0.05)),
                new VisionPageResult.Item(Kind.FACE_PHOTO, box(0.6, 0.1, 0.2, 0.2))), false);
        TenantRedactionPolicy defaults = TenantRedactionPolicy.defaults(TenantId.generate());
        List<Candidate> found = VisionFindings.of(result, defaults);
        assertEquals(List.of(EntityType.SSN), found.stream().map(Candidate::type).toList());
        assertTrue(found.get(0).confidence() < defaults.autoRedactThreshold());
        assertTrue(found.get(0).location().boundingBox().width() > 0.1, "a margin around the value");
        assertEquals(3, VisionFindings.of(result, policy(EntityType.SSN, EntityType.SIGNATURE, EntityType.FACE_PHOTO))
                .size());
    }

    @Test
    void thePromptsKindsBecomeTheEntitysKinds() {
        assertEquals(EntityType.BANK_ACCOUNT_NUMBER,
                VisionFindings.type(Kind.BANK_ACCOUNT, Set.of(EntityType.BANK_ACCOUNT_NUMBER)));
        assertEquals(EntityType.BANK_ROUTING_NUMBER,
                VisionFindings.type(Kind.ROUTING_NUMBER, Set.of(EntityType.BANK_ROUTING_NUMBER)));
        assertEquals(EntityType.ITIN, VisionFindings.type(Kind.SSN, Set.of(EntityType.ITIN)));
        assertEquals(EntityType.PASSPORT_NUMBER,
                VisionFindings.type(Kind.GOVERNMENT_ID, Set.of(EntityType.PASSPORT_NUMBER)));
        assertEquals(EntityType.DRIVERS_LICENSE_NUMBER, VisionFindings.type(Kind.GOVERNMENT_ID,
                Set.of(EntityType.PASSPORT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER)));
        for (Kind kind : Kind.values()) assertNull(VisionFindings.type(kind, Set.of()), kind.name());
    }

    @Test
    void aPageThatWasNotReadOrNotFullyPlacedGoesToAPerson() {
        TenantRedactionPolicy policy = TenantRedactionPolicy.defaults(TenantId.generate());
        for (VisionPageResult result : List.of(VisionPageResult.notRead(2, "LV-AI-008", "MODEL_DIGEST_MISMATCH"),
                VisionPageResult.notRead(2, null, "VISION_OFF"), VisionPageResult.read(2, VISION, List.of(), true))) {
            List<Candidate> found = VisionFindings.of(result, policy);
            assertEquals(1, found.size());
            assertEquals(EntityType.UNREAD_PAGE, found.get(0).type());
            assertTrue(found.get(0).unlocated(), "no place: it can never be redacted without a decision");
            assertEquals(Set.of(DetectionPath.PAGE_CHECK), found.get(0).origin().paths());
        }
        assertTrue(VisionFindings.of(VisionPageResult.read(2, VISION, List.of(), false), policy).isEmpty());
    }

    /**
     * Task 0190: a page whose answer stopped before the end keeps the items it gave and goes to a person with its own
     * reason (READ_IN_PART, not "an item could not be placed"); the vision job's file keeps it; and a page read in part is
     * always incomplete.
     */
    @Test
    void aPageReadInPartKeepsItsItemsAndItsPageCheckSaysSo() throws Exception {
        VisionPageResult result = VisionPageResult.readInPart(3, VISION,
                List.of(new VisionPageResult.Item(Kind.SSN, box(0.1, 0.2, 0.3, 0.04))));
        assertTrue(result.read() && result.incomplete());
        List<Candidate> found = VisionFindings.of(result, policy(EntityType.SSN));
        assertEquals(List.of(EntityType.SSN, EntityType.UNREAD_PAGE), found.stream().map(Candidate::type).toList());
        assertEquals(VisionPageResult.READ_IN_PART, found.get(1).source().version());
        assertEquals(VisionPageResult.READ_IN_PART, found.get(1).placement().reason());
        assertEquals("ITEM_NOT_PLACED", VisionFindings.of(VisionPageResult.read(3, VISION, List.of(), true),
                policy(EntityType.SSN)).get(0).source().version(), "an item not placed keeps its own reason");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        VisionFindings.write(new DataOutputStream(out), result);
        assertEquals(result, VisionFindings.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray()))));
        assertEquals(result, result.withItems(result.items()), "moving boxes keeps a page read in part");

        assertThrows(IllegalArgumentException.class, () -> new VisionPageResult(3, true, null,
                VisionPageResult.READ_IN_PART, VISION, List.of(), false), "never read in part and complete");
        assertThrows(IllegalArgumentException.class, () -> new VisionPageResult(3, true, null, "OTHER", VISION,
                List.of(), true), "a read page carries no other reason");
    }

    @Test
    void aBoxAtTheEdgeOfThePageStaysOnIt() {
        VisionPageResult result = VisionPageResult.read(1, VISION,
                List.of(new VisionPageResult.Item(Kind.SSN, box(0.9, 0.98, 0.1, 0.02))), false);
        BoundingBox b = VisionFindings.of(result, policy(EntityType.SSN)).get(0).location().boundingBox();
        assertTrue(b.left() + b.width() <= 1.0 && b.top() + b.height() <= 1.0);
    }

    @Test
    void theVisionFileAndTheBatchFileComeBackAsTheyWere() throws Exception {
        for (VisionPageResult result : List.of(VisionPageResult.notRead(7, null, "VISION_OFF"),
                VisionPageResult.notRead(7, "LV-AI-004", "MODEL_NOT_INSTALLED"),
                VisionPageResult.read(7, VISION, List.of(new VisionPageResult.Item(Kind.SIGNATURE,
                        box(0.1, 0.2, 0.3, 0.4))), true),
                VisionPageResult.read(8, VISION, List.of(new VisionPageResult.Item(Kind.ROUTING_NUMBER,
                        box(0.1, 0.2, 0.3, 0.4), true)), false))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            VisionFindings.write(new DataOutputStream(out), result);
            assertEquals(result, VisionFindings.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray()))));
        }
        PageBatchFindings.Result batch = new PageBatchFindings.Result("SSN", 1, List.of(
                text(EntityType.SSN, box(0.1, 0.2, 0.3, 0.4), 0.9)), List.of(TEXT));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PageBatchFindings.write(new DataOutputStream(out), batch);
        assertEquals(batch, PageBatchFindings.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray()))));
    }

    @Test
    void modelTextIsSafeToStoreAndReadBack() {
        AiModel odd = AiModel.of("a b;c|d", null, " ");
        assertEquals("a_b_c_d|unknown|" + AiModel.NO_DIGEST, odd.encode());
        assertEquals(odd, AiModel.decode(odd.encode()));
        assertThrows(IllegalArgumentException.class, () -> new AiModel("a;b", "1", "d"));
        FindingOrigin both = FindingOrigin.of(DetectionPath.VISION, List.of(VISION))
                .with(FindingOrigin.of(DetectionPath.TEXT, List.of(TEXT, VISION)));
        assertEquals(both, FindingOrigin.decode(both.encodePaths(), both.encodeModels()));
        assertEquals("TEXT+VISION", both.encodePaths());
        assertEquals(FindingOrigin.NOT_RECORDED, FindingOrigin.decode(null, null));
    }

    @Test
    void theNewKindsAreOffByDefaultAndAnUnreadPageIsNeverAKindToSwitchOnOrOff() {
        assertFalse(TenantRedactionPolicy.defaults(TenantId.generate()).isEnabled(EntityType.SIGNATURE));
        assertTrue(RedactionCatalog.kinds().containsAll(Set.of(EntityType.SIGNATURE, EntityType.FACE_PHOTO)));
        assertFalse(RedactionCatalog.kinds().contains(EntityType.UNREAD_PAGE));
    }

    /**
     * Task 0163 (E11), DET-16: a vision finding over a value the text path covers merges into it, no second item, and
     * keeps the text path's own placement.
     */
    @Test
    void aVisionFindingOverACoveredValueOfItsKindMergesIntoIt() {
        Candidate text = placed(text(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02), 0.95),
                FindingPlacement.automatic(Reader.PDF_TEXT, Method.PATTERN, How.READER_WORDS));
        Candidate vision = placed(vision(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02)),
                FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX));
        List<Candidate> merged = VisionFindings.merge(List.of(text), List.of(vision));
        assertEquals(1, merged.size());
        assertNull(merged.get(0).placement().reason());
        assertEquals(Reader.PDF_TEXT, merged.get(0).placement().reader());
    }

    /**
     * Task 0163 (E11, replaces 0160 V38 "the text kind wins"), DET-16: another kind at the very same place is one box,
     * and a person decides which kind it is.
     */
    @Test
    void anotherKindAtTheSamePlaceGoesToAPerson() {
        Candidate text = placed(text(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02), 0.95),
                FindingPlacement.automatic(Reader.PDF_TEXT, Method.PATTERN, How.READER_WORDS));
        Candidate vision = placed(vision(EntityType.DATE_OF_BIRTH, box(0.10, 0.20, 0.20, 0.02)),
                FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX));
        List<Candidate> merged = VisionFindings.merge(List.of(text), List.of(vision));
        assertEquals(1, merged.size());
        assertEquals(FindingPlacement.KINDS_DISAGREE, merged.get(0).placement().reason());
        // One family (an SSN and an ITIN, a licence and a passport) is one kind: no disagreement.
        Candidate itin = placed(vision(EntityType.ITIN, box(0.10, 0.20, 0.20, 0.02)),
                FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX));
        assertNull(VisionFindings.merge(List.of(text), List.of(itin)).get(0).placement().reason());
    }

    /**
     * Task 0163, audit bug 2 (0160 V12): a box the model drew implausibly asks for a person; merged into a value the text
     * path placed itself, the text's place stands. An OCR field the guard could not settle, merged with a box the model
     * placed, takes the model's place.
     */
    @Test
    void aReasonForAPersonStaysUnlessTheOtherReaderPlacedTheValue() {
        Candidate text = placed(text(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02), 0.95),
                FindingPlacement.automatic(Reader.PDF_TEXT, Method.PATTERN, How.READER_WORDS));
        Candidate implausible = placed(vision(EntityType.SSN, box(0.10, 0.20, 0.0015, 0.02)),
                VisionFindings.modelBox(box(0.10, 0.20, 0.0015, 0.02), false));
        assertEquals(VisionFindings.IMPLAUSIBLE_BOX, implausible.placement().reason());
        assertNull(VisionFindings.merge(List.of(text), List.of(implausible)).get(0).placement().reason());

        Candidate unsure = placed(text(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02), 0.50), FindingPlacement.forPerson(
                Reader.OCR, Method.PATTERN, How.READER_WORDS, FindingPlacement.UNREADABLE_AFTER_LABEL));
        Candidate model = placed(vision(EntityType.SSN, box(0.10, 0.20, 0.20, 0.02)),
                FindingPlacement.automatic(Reader.VISION, Method.AI_MODEL, How.MODEL_BOX));
        assertNull(VisionFindings.merge(List.of(unsure), List.of(model)).get(0).placement().reason());
        // A doubt about the kind is not settled by another reader's box.
        Candidate stoodIn = placed(vision(EntityType.ITIN, box(0.10, 0.20, 0.20, 0.02)), FindingPlacement.forPerson(
                Reader.VISION, Method.AI_MODEL, How.MODEL_BOX, FindingPlacement.KIND_UNSURE));
        assertEquals(FindingPlacement.KIND_UNSURE,
                VisionFindings.merge(List.of(stoodIn), List.of(model)).get(0).placement().reason());
    }

    private static Candidate placed(Candidate c, FindingPlacement placement) {
        return new Candidate(c.type(), c.location(), c.confidence(), c.source(), c.origin(), placement);
    }

    private static TenantRedactionPolicy policy(EntityType first, EntityType... more) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(first, more), 0.8, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now());
    }

    private static Candidate text(EntityType type, BoundingBox box, double confidence) {
        return new Candidate(type, FindingLocation.withBounds(1, 5, 16, box), confidence,
                new DetectorSource("rules+ai", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of(TEXT)));
    }

    private static Candidate vision(EntityType type, BoundingBox box) {
        return new Candidate(type, FindingLocation.withBounds(1, 0, 0, box), VisionFindings.VISION_CONFIDENCE,
                new DetectorSource("vision", "vision-prompt-v2"), FindingOrigin.of(DetectionPath.VISION, List.of(VISION)));
    }

    private static BoundingBox box(double l, double t, double w, double h) {
        return BoundingBox.of(l, t, w, h);
    }
}
