package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.decide.shapes.CardCheck;
import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.ValueShape;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Item;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An off-kind picture item is weighed as an asked kind only when it passes that kind's own check. Those checks live in
 * the domain (the picture AI's adapter uses them too); here they are held to the rules readers' checks, so the two
 * cannot drift apart. Made-up values only.
 */
class OffKindChecksAgreeTest {

    private static final BoundingBox BOX = BoundingBox.of(0.2, 0.3, 0.2, 0.03);
    private static final AiModel MODEL = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    /** Whether an item the model named a face photo (never asked) is weighed as {@code asked}. */
    private static boolean weighedAs(Kind asked, String text) {
        List<Item> kept = VisionPageResult.read(1, MODEL, List.of(new Item(Kind.FACE_PHOTO, BOX, false, text, null)),
                false).onlyOf(EnumSet.of(asked)).items();
        return kept.size() == 1 && kept.get(0).kind() == asked;
    }

    @Test
    void ssnItemsFollowTheSsaRulesAsTheRulesDo() {
        for (String v : List.of("589-26-2241", "589262241", "000-12-3456", "666-12-3456", "589-00-2241",
                "589-26-0000", "123-45-6789", "078-05-1120", "912-78-1234", "912-78-0000", "912-00-1234",
                "912-45-1234")) {
            String d = v.replaceAll("\\D", "");
            boolean rules = d.charAt(0) == '9'
                    ? OwnLabelRule.shapeOf(EntityType.ITIN, v, TODAY) != ValueShape.NONE
                            && !d.startsWith("00", 3) && !d.endsWith("0000")
                    : OwnLabelRule.issuable(d) && !OwnLabelRule.neverValid(d);
            assertEquals(rules, weighedAs(Kind.SSN, v), v);
        }
    }

    @Test
    void cardItemsNeedTheCheckDigitAsTheRulesDo() {
        for (String v : List.of("4111 1111 1111 1111", "4111 1111 1111 1112", "5555555555554444", "378282246310005",
                "4111 1111 111", "1234 5678 9012 3456")) {
            String d = v.replaceAll("\\D", "");
            boolean rules = d.length() >= 13 && d.length() <= 19 && CardCheck.passes(d);
            assertEquals(rules, weighedAs(Kind.CREDIT_CARD_NUMBER, v), v);
        }
    }

    @Test
    void scoreCvvAndAccountAgreeWithTheRulesShapes() {
        for (String v : List.of("712", "300", "850", "299", "851", "71")) {
            assertEquals(OwnLabelRule.shapeOf(EntityType.CREDIT_SCORE, v, TODAY) == ValueShape.VALID,
                    weighedAs(Kind.CREDIT_SCORE, v), v);
        }
        for (String v : List.of("482", "4821", "48", "48210")) {
            assertEquals(OwnLabelRule.shapeOf(EntityType.CVV, v, TODAY) == ValueShape.VALID, weighedAs(Kind.CVV, v), v);
        }
        for (String v : List.of("4410", "44100", "4410098765", "441-009-8765", "123456789012345678", "AB44100")) {
            assertEquals(OwnLabelRule.shapeOf(EntityType.BANK_ACCOUNT_NUMBER, v, TODAY) == ValueShape.VALID,
                    weighedAs(Kind.BANK_ACCOUNT, v), v);
        }
    }

    @Test
    void everyBirthDateTheRulesTakeIsARealDateHereAndImpossibleOnesAreNone() {
        for (String v : List.of("03/14/1979", "14/03/1979", "1979-03-14", "03-14-79", "March 14, 1979", "14 Mar 1979")) {
            assertTrue(OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, v, TODAY) != ValueShape.VALID
                    || weighedAs(Kind.DATE_OF_BIRTH, v), v + ": the rules take it, so must the picture's check");
        }
        for (String v : List.of("13/45/2020", "02/30/1980", "00/00/0000")) {
            assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.DATE_OF_BIRTH, v, TODAY), v);
            assertEquals(false, weighedAs(Kind.DATE_OF_BIRTH, v), v);
        }
    }

    @Test
    void noOffKindItemIsEverWeighedAsAGovernmentId() {
        for (String v : List.of("X12345678", "D4417202", "P<ESPDOE<<JANE", "123456789")) {
            assertEquals(false, weighedAs(Kind.GOVERNMENT_ID, v), v);
        }
    }
}
