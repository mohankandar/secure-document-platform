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
 * An item of a kind that was not asked is discarded unless its characters pass an asked kind's own check; then it is
 * weighed as that kind (0 leaks first). Never by a generic shape (no over-redaction). Made-up values only.
 */
class VisionPageResultOnlyOfTest {
    private static final BoundingBox BOX = BoundingBox.of(0.2, 0.3, 0.2, 0.03);
    private static final com.securedoc.platform.domain.finding.AiModel MODEL =
            new com.securedoc.platform.domain.finding.AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));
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
        assertEquals(Kind.SSN, VisionPageResult.shapeOf("589 26 2241", EnumSet.of(Kind.SSN, Kind.BANK_ACCOUNT,
                Kind.DATE_OF_BIRTH)));
        assertEquals(Kind.CREDIT_CARD_NUMBER, VisionPageResult.shapeOf("5555 5555 5555 4444", EnumSet.of(
                Kind.CREDIT_CARD_NUMBER, Kind.BANK_ACCOUNT)));
        assertEquals(Kind.BANK_ACCOUNT, VisionPageResult.shapeOf("4410098765", EnumSet.of(Kind.SSN, Kind.BANK_ACCOUNT)));
        assertNull(VisionPageResult.shapeOf("Member", all), "no digit: no kind");
    }

    @Test
    void theLoopedItemsFollowTheSameRule() {
        VisionPageResult result = VisionPageResult.readInPart(1, MODEL, List.of(),
                List.of(new Item(Kind.BANK_ACCOUNT, BOX, false, "589262241", null), new Item(Kind.CVV, BOX)))
                .onlyOf(SSN_DOB);
        assertEquals(List.of(Kind.SSN), result.looped().stream().map(Item::kind).toList());
    }

    @Test
    void aPassportNumberWithPassportsOffNeverBecomesALicenceOrAnyIdItem() {
        Set<Kind> licenceOn = EnumSet.of(Kind.SSN, Kind.DATE_OF_BIRTH, Kind.GOVERNMENT_ID, Kind.BANK_ACCOUNT);
        // The model named it something not asked (a face photo's caption, say): it has no own check of an ID kind.
        assertEquals(List.of(), kept(licenceOn, new Item(Kind.FACE_PHOTO, BOX, false, "X12345678", "Passport No.")));
        assertEquals(List.of(), kept(licenceOn, new Item(Kind.SIGNATURE, BOX, false, "P<ESPDOE<<JANE", null)));
        assertNull(VisionPageResult.shapeOf("D4417202", EnumSet.of(Kind.SSN, Kind.GOVERNMENT_ID)));
    }

    @Test
    void nineDigitsAreAnSsnItemOnlyByTheSsaRules() {
        Set<Kind> ssn = EnumSet.of(Kind.SSN);
        assertNull(VisionPageResult.shapeOf("000-12-3456", ssn), "area 000");
        assertNull(VisionPageResult.shapeOf("666-12-3456", ssn), "area 666");
        assertNull(VisionPageResult.shapeOf("589-00-2241", ssn), "group 00");
        assertNull(VisionPageResult.shapeOf("589-26-0000", ssn), "serial 0000");
        assertNull(VisionPageResult.shapeOf("123-45-6789", ssn), "a number no person holds");
        assertEquals(Kind.SSN, VisionPageResult.shapeOf("589262241", ssn), "written together too");
        assertEquals(Kind.SSN, VisionPageResult.shapeOf("912-78-1234", ssn), "a 9xx value: an ITIN's rules");
        assertNull(VisionPageResult.shapeOf("912-78-0000", ssn));
    }

    @Test
    void aCardItemOnlyWithItsCheckDigit() {
        Set<Kind> card = EnumSet.of(Kind.CREDIT_CARD_NUMBER);
        assertEquals(Kind.CREDIT_CARD_NUMBER, VisionPageResult.shapeOf("4111 1111 1111 1111", card));
        assertNull(VisionPageResult.shapeOf("4111 1111 1111 1112", card), "fails Luhn");
        assertNull(VisionPageResult.shapeOf("4111 1111 111", card), "too short");
    }

    @Test
    void aDateOfBirthItemOnlyForARealDate() {
        Set<Kind> dob = EnumSet.of(Kind.DATE_OF_BIRTH);
        assertEquals(Kind.DATE_OF_BIRTH, VisionPageResult.shapeOf("03/14/1979", dob));
        assertEquals(Kind.DATE_OF_BIRTH, VisionPageResult.shapeOf("14/03/1979", dob), "day first");
        assertEquals(Kind.DATE_OF_BIRTH, VisionPageResult.shapeOf("1979-03-14", dob));
        assertEquals(Kind.DATE_OF_BIRTH, VisionPageResult.shapeOf("March 14, 1979", dob));
        assertEquals(Kind.DATE_OF_BIRTH, VisionPageResult.shapeOf("02/29/00", dob), "2000 had one");
        assertNull(VisionPageResult.shapeOf("13/45/2020", dob));
        assertNull(VisionPageResult.shapeOf("02/30/1980", dob));
        assertNull(VisionPageResult.shapeOf("Marks 14 1979", dob), "not a month's name");
        assertNull(VisionPageResult.shapeOf("ISS 03/14/1979 EXP", dob), "a date among other words is not the item");
    }

    @Test
    void aScoreOrACvvNeverRekindsAndAnAccountGoesByItsOwnCheck() {
        assertNull(VisionPageResult.shapeOf("712", EnumSet.of(Kind.CREDIT_SCORE)), "a score is a count, too weak");
        assertNull(VisionPageResult.shapeOf("4821", EnumSet.of(Kind.CVV)), "a CVV is a count, too weak");
        assertEquals(Kind.BANK_ACCOUNT, VisionPageResult.shapeOf("44100", EnumSet.of(Kind.BANK_ACCOUNT)));
        assertNull(VisionPageResult.shapeOf("4410", EnumSet.of(Kind.BANK_ACCOUNT)), "four digits: a last four");
        assertNull(VisionPageResult.shapeOf("AB44100", EnumSet.of(Kind.BANK_ACCOUNT)), "letters: no account");
    }

    @Test
    void anSsnWithSsnsOffIsTheCustomersChoiceNotAnAccount() {
        Set<Kind> accounts = EnumSet.of(Kind.BANK_ACCOUNT);
        assertEquals(List.of(), kept(accounts, new Item(Kind.SSN, BOX, false, "589-26-2241", "SSN")));
        assertEquals(List.of(), kept(accounts, new Item(Kind.GOVERNMENT_ID, BOX, false, "589262241", null)));
    }

    @Test
    void aRoutingNumberWithRoutingOffIsTheCustomersChoiceNotAnAccount() {
        Set<Kind> accounts = EnumSet.of(Kind.BANK_ACCOUNT, Kind.DATE_OF_BIRTH);
        assertEquals(List.of(), kept(accounts, new Item(Kind.ROUTING_NUMBER, BOX, false, "021000021", "Routing")));
        // A card with cards off, the same.
        assertEquals(List.of(), kept(accounts, new Item(Kind.CREDIT_CARD_NUMBER, BOX, false, "4111111111111111", null)));
        // Digits that pass no off kind's strong check are still an account (the leak-side net stays).
        assertEquals(List.of(Kind.BANK_ACCOUNT), kept(accounts, new Item(Kind.GOVERNMENT_ID, BOX, false, "4410098765",
                null)).stream().map(Item::kind).toList());
    }

    @Test
    void threeOrFourDigitsOfAnotherKindAreNeverACvvOrAScore() {
        Set<Kind> cvvAndScore = EnumSet.of(Kind.CVV, Kind.CREDIT_SCORE);
        assertEquals(List.of(), kept(cvvAndScore, new Item(Kind.BANK_ACCOUNT, BOX, false, "712", null)));
        assertEquals(List.of(), kept(cvvAndScore, new Item(Kind.DATE_OF_BIRTH, BOX, false, "2026", "Year")));
    }

    @Test
    void anAskedStrongCheckIsTriedBeforeAnOffOne() {
        // Nine digits that pass both the SSN check (asked) and the routing check (off): weighed as an SSN, 0 leaks first.
        assertEquals(Kind.SSN, VisionPageResult.shapeOf("589-26-2241", EnumSet.of(Kind.SSN, Kind.BANK_ACCOUNT)));
        assertEquals(Kind.SSN, VisionPageResult.shapeOf("589262246", EnumSet.of(Kind.SSN, Kind.BANK_ACCOUNT)));
    }
}
