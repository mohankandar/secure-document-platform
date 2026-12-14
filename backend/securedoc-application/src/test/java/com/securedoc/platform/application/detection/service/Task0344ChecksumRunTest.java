package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0344 (design chat 12 Dec 15:02 and 18:01; v6e-16): a card or routing number the page's words would drop for an
 * invalid shape is kept when the model's own characters pass the checksum and share a run with the page's words; with
 * an own label it is covered, without one a person decides. Switch {@code securedoc.detection.checksum-run.enabled},
 * default off. Made-up values (the usual test card number, a made-up ABA-valid routing number).
 */
class Task0344ChecksumRunTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 12);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v3", "d".repeat(64));
    /** Over the card number's four words, not its label after it. */
    private static final BoundingBox CARD_BOX = BoundingBox.of(0.195, 0.196, 0.16, 0.02);
    private static final BoundingBox ROUTING_BOX = BoundingBox.of(0.245, 0.196, 0.08, 0.02);

    @BeforeEach
    void on() {
        VisionFindings.checksumRun(true);
    }

    @AfterEach
    void off() {
        VisionFindings.checksumRun(false);
    }

    /**
     * A card row whose first group OCR misread (v6e-16: "6011" read "GON") and whose label the page's words do not give
     * (on v6e-16 the rule did not take the bracketed label after the value as the card's): the page's words alone drop
     * the proposal (D1, SHAPE_NOT_VALID). A label the page does give sends the item to a person instead (0190's path).
     */
    private static PageText cardRow() {
        return new Page().row(0.200, "GON", 0.200, "1488", 0.240, "0343", 0.280, "6467", 0.320).build();
    }

    /** C's review 13 Dec, item 7: the page's words share only a repeated group with the model's card. */
    private static PageText repeatedRow() {
        return new Page().row(0.200, "GON", 0.200, "1111", 0.240, "1111", 0.280, "1111", 0.320).build();
    }

    @Test
    void switchedOffTheItemIsDroppedAsBefore() {
        VisionFindings.checksumRun(false);
        assertTrue(vision(cardRow(), item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4539 1488 0343 6467", "Credit Card #"))
                .isEmpty());
    }

    @Test
    void aValidChecksumASharedRunAndItsOwnLabelCoverIt() {
        List<Candidate> card = vision(cardRow(),
                item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4539 1488 0343 6467", "(Credit Card #)"));
        assertEquals(1, card.size());
        assertEquals(EntityType.CREDIT_CARD_NUMBER, card.get(0).type());
        assertNull(card.get(0).placement().reason(), "covered");
        assertEquals("credit card", card.get(0).placement().labelWords());
    }

    @Test
    void withoutAnOwnLabelAPersonDecides() {
        List<Candidate> card = vision(cardRow(), item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4539 1488 0343 6467", null));
        assertEquals(1, card.size());
        assertEquals("STRONG_SHAPE_NO_LABEL", card.get(0).placement().reason());
    }

    @Test
    void aCoveredAndAnAskedReadingOfOneCardAtOnePlaceMakeOneFindingAndTheCoverWins() {
        // Design chat 20:55: 'already covered' through merge. Two outputs of this rule at the same place (one with its
        // own label, covered; one without, asked) make one finding, covered (C's review 13 Dec, item 8: named for what
        // it proves; merge keeps the covered placement whichever reader it came from).
        List<Candidate> covered = vision(cardRow(),
                item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4539 1488 0343 6467", "Credit Card #"));
        List<Candidate> asked = vision(cardRow(), item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4539 1488 0343 6467", null));
        assertEquals("STRONG_SHAPE_NO_LABEL", asked.get(0).placement().reason());
        List<Candidate> merged = VisionFindings.merge(covered, asked);
        assertEquals(1, merged.size());
        assertNull(merged.get(0).placement().reason(), "the cover wins; nothing is asked");
    }

    @Test
    void aFailedChecksumStaysDropped() {
        assertTrue(vision(cardRow(), item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4539 1488 0343 6468", "Credit Card #"))
                .isEmpty(), "a must-not the model reads as a card but that fails Luhn is never covered");
    }

    @Test
    void aValueThePageDoesNotShowStaysDropped() {
        // Luhn-valid, but it shares no run of four with the page's words there: the model read another value. This
        // rule does not fire; whatever the earlier rules decide, the switch changes nothing.
        VisionPageResult.Item other = item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "5500 0000 0000 0004", "Credit Card #");
        List<String> on = reasons(vision(cardRow(), other));
        VisionFindings.checksumRun(false);
        assertEquals(reasons(vision(cardRow(), other)), on);
    }

    @Test
    void aRunThatIsOnlyARepeatedGroupStaysDropped() {
        // C's review 13 Dec, item 7: "1111 1111 1111" on the page and a Luhn-valid 4111 card from the model share only
        // repeats of "1": no evidence the model read this value. Dropped, as with the switch off.
        VisionPageResult.Item card = item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4111 1111 1111 1111", "Credit Card #");
        assertTrue(vision(repeatedRow(), card).isEmpty());
    }

    @Test
    void aSharedRunOfThreeStaysDropped() {
        PageText three = new Page().row(0.200, "ZZZZ", 0.200, "ZZZZ", 0.240, "ZZZZ", 0.280, "Z467", 0.320).build();
        assertEquals(3, VisionFindings.sharedRun("ZZZZ ZZZZ ZZZZ Z467", "4539 1488 0343 6467"));
        assertTrue(vision(three, item(Kind.CREDIT_CARD_NUMBER, CARD_BOX, "4539 1488 0343 6467", "Credit Card #"))
                .isEmpty(), "a run of 3 is under the 4 asked for");
    }

    @Test
    void aRoutingNumberByItsAbaChecksumAndLabel() {
        PageText page = new Page().row(0.200, "Bank", 0.150, "O1100001S", 0.250).build();
        List<Candidate> covered = vision(page, item(Kind.ROUTING_NUMBER, ROUTING_BOX, "011000015", "Routing"));
        assertEquals(1, covered.size());
        assertNull(covered.get(0).placement().reason(), "covered");
        List<Candidate> failed = vision(page, item(Kind.ROUTING_NUMBER, ROUTING_BOX, "011000016", "Routing"));
        assertTrue(failed.isEmpty(), "ABA fails: stays dropped");
    }

    @Test
    void aCheckLineItemGoesItsOwnWayWithTheSwitchOnOrOff() {
        // The MICR line has its own rule (0178): covered there or a person's, never this rule's.
        PageText page = new Page().row(0.900, "|:O1100001S|:", 0.240, "123456789|'", 0.340).build();
        VisionPageResult.Item micr = new VisionPageResult.Item(Kind.ROUTING_NUMBER, BoundingBox.of(0.235, 0.896, 0.1,
                0.02), true, "011000015", null);
        List<String> on = reasons(vision(page, micr));
        VisionFindings.checksumRun(false);
        List<String> off = reasons(vision(page, micr));
        assertEquals(off, on);
    }

    private static List<String> reasons(List<Candidate> found) {
        return found.stream().map(c -> c.type() + ":" + c.placement().reason()).toList();
    }

    @Test
    void otherKindsAreNotTouched() {
        PageText page = new Page().row(0.200, "Ref", 0.150, "4111-1111-1111", 0.250).build();
        assertEquals(List.of(), vision(page, item(Kind.BANK_ACCOUNT, ROUTING_BOX, "4111111111111111", null)).stream()
                .filter(c -> c.placement().reason() == null).toList(), "an account number is never covered by 0344");
    }

    @Test
    void sharedRunReadsLettersOcrTakesForDigits() {
        assertEquals(11, VisionFindings.sharedRun("GON 8877 7474 7224", "6011 5877 7474 7224"), "v6e-16's card");
        assertEquals(8, VisionFindings.sharedRun("O1100001S", "011000015"), "O read as 0");
        assertEquals(0, VisionFindings.sharedRun("GON 1111 1111 1111", "4111 1111 1111 1111"), "only repeats of 1");
        assertEquals(4, VisionFindings.sharedRun("1234 1234", "4123 4123 4123"), "its repeats add nothing to one group");
        assertTrue(VisionFindings.repeatedGroup("0000") && VisionFindings.repeatedGroup("121212"));
        assertTrue(!VisionFindings.repeatedGroup("01100001") && !VisionFindings.repeatedGroup("87774747224"));
    }

    private static VisionPageResult.Item item(Kind kind, BoundingBox box, String text, String label) {
        return new VisionPageResult.Item(kind, box, false, text, label);
    }

    private static List<Candidate> vision(PageText page, VisionPageResult.Item item) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(item), false), policy(), page, false, TODAY);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.CREDIT_CARD_NUMBER,
                EntityType.BANK_ROUTING_NUMBER, EntityType.BANK_ACCOUNT_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }

    /** A read page built row by row: word, left, word, left, … at the row's top (as in Task0184VisionOwnWordsTest). */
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
                spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, 0.9));
            }
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
