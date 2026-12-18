package com.securedoc.platform.domain.vision;

import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult.Item;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * R25-A2 (design chat 17 Dec): an item of a kind that was not asked is discarded only if its characters can't be an
 * asked kind; if they fit one, it is weighed as that kind (0 leaks first). Made-up values only.
 */
class VisionPageResultOnlyOfTest {
    private static final BoundingBox BOX = BoundingBox.of(0.2, 0.3, 0.2, 0.03);
    private static final com.securedoc.platform.domain.finding.AiModel MODEL =
            new com.securedoc.platform.domain.finding.AiModel("vl:1", "vision-prompt-v6", "d".repeat(64));
    private static final Set<Kind> SSN_DOB = EnumSet.of(Kind.SSN, Kind.DATE_OF_BIRTH);

    private static List<Item> kept(Set<Kind> asked, Item... items) {
        return VisionPageResult.read(1, MODEL, List.of(items), false).onlyOf(asked).items();
    }

    @Test
    void nineDigitsTheModelNamedSomethingElseWhileSsnIsAskedAreAnSsnItem() {
        List<Item> kept = kept(SSN_DOB, new Item(Kind.BANK_ACCOUNT, BOX, false, "589-26-2241", "Member No."));
        assertEquals(1, kept.size());
        assertEquals(Kind.SSN, kept.get(0).kind());
        assertEquals(BOX, kept.get(0).box());
        assertEquals("589-26-2241", kept.get(0).text());
        assertEquals("Member No.", kept.get(0).labelWords(), "the model's label words go with it to the decision");
    }

    @Test
    void anItemOfAnAskedKindIsKeptAsItIs() {
        Item ssn = new Item(Kind.SSN, BOX, false, "anything", null);
        assertEquals(List.of(ssn), kept(SSN_DOB, ssn));
    }

    @Test
    void anOffKindItemWhoseCharactersFitNoAskedKindIsDiscarded() {
        assertEquals(List.of(), kept(SSN_DOB, new Item(Kind.BANK_ACCOUNT, BOX, false, "4410098765", null)),
                "ten digits: no SSN, no date");
        assertEquals(List.of(), kept(SSN_DOB, new Item(Kind.CREDIT_SCORE, BOX, false, "712", null)));
    }

    @Test
    void anOffKindItemWithNoCharactersIsDiscarded() {
        assertEquals(List.of(), kept(SSN_DOB, new Item(Kind.ROUTING_NUMBER, BOX)));
        assertEquals(List.of(), kept(SSN_DOB, new Item(Kind.FACE_PHOTO, BOX)));
    }

    @Test
    void aDateTheModelNamedSomethingElseIsADateOfBirthItemWhenThatIsAsked() {
        assertEquals(Kind.DATE_OF_BIRTH,
                kept(SSN_DOB, new Item(Kind.GOVERNMENT_ID, BOX, false, "03/14/1979", "ISS")).get(0).kind());
        assertEquals(Kind.DATE_OF_BIRTH,
                kept(SSN_DOB, new Item(Kind.GOVERNMENT_ID, BOX, false, "14 Mar 1979", null)).get(0).kind());
    }

    @Test
    void theStrongShapeIsTriedFirst() {
        Set<Kind> all = EnumSet.allOf(Kind.class);
        assertEquals(Kind.SSN, VisionPageResult.shapeOf("123 45 6789", EnumSet.of(Kind.SSN, Kind.BANK_ACCOUNT,
                Kind.DATE_OF_BIRTH)));
        assertEquals(Kind.CREDIT_CARD_NUMBER, VisionPageResult.shapeOf("5555 5555 5555 4444", EnumSet.of(
                Kind.CREDIT_CARD_NUMBER, Kind.BANK_ACCOUNT)));
        assertEquals(Kind.BANK_ACCOUNT, VisionPageResult.shapeOf("4410098765", EnumSet.of(Kind.SSN, Kind.BANK_ACCOUNT)));
        assertEquals(Kind.GOVERNMENT_ID, VisionPageResult.shapeOf("D4417202", EnumSet.of(Kind.SSN,
                Kind.GOVERNMENT_ID)));
        assertNull(VisionPageResult.shapeOf("Member", all), "no digit: no kind");
    }

    @Test
    void theLoopedItemsFollowTheSameRule() {
        VisionPageResult result = VisionPageResult.readInPart(1, MODEL, List.of(),
                List.of(new Item(Kind.BANK_ACCOUNT, BOX, false, "589262241", null), new Item(Kind.CVV, BOX)))
                .onlyOf(SSN_DOB);
        assertEquals(List.of(Kind.SSN), result.looped().stream().map(Item::kind).toList());
    }
}
