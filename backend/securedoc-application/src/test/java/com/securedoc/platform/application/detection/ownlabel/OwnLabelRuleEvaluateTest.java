package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.detection.ownlabel.Outcome.Decision;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0162: the evaluator on whole pages: the own label by position (D4), never by character distance; shapes (D3);
 * labels of something else (D10, DET-12). Synthetic values only.
 */
class OwnLabelRuleEvaluateTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    /** The outcome for the {@code occurrence}-th (1-based) appearance of {@code value} on a plain-text page. */
    private static Outcome eval(EntityType kind, String page, String value, int occurrence) {
        int at = -1;
        for (int i = 0; i < occurrence; i++) at = page.indexOf(value, at + 1);
        if (at < 0) throw new IllegalArgumentException("value not on page");
        return OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static Outcome eval(EntityType kind, String page, String value) {
        return eval(kind, page, value, 1);
    }

    // -------------------------------------------------------------------------------------------- task 0167

    @Test
    @DisplayName("Task 0167: a label right after the value, ending the row or closing a bracket, is its own")
    void labelAfterTheValue() {
        String page = "Applicant 04/05/1961 is the birthday";
        int at = page.indexOf("04/05/1961");
        Evidence e = OwnLabelRule.evidence(EntityType.DATE_OF_BIRTH, ValueShape.VALID, PageWords.fromText(page),
                ValuePlace.ofText(at, at + 10), false);
        assertEquals(new FoundLabel("birthday", LabelPlace.AFTER_ON_ROW, EntityType.DATE_OF_BIRTH), e.ownLabel());
        assertEquals(Decision.COVER, eval(EntityType.DATE_OF_BIRTH, "J. Sample 04/05/1961 (DOB)", "04/05/1961").decision());
        // A label followed by a number starts the next field.
        assertEquals(Decision.DROP,
                eval(EntityType.DATE_OF_BIRTH, "Applicant 04/05/1961 birthday party 06/07/2020", "04/05/1961").decision());
    }

    @Test
    @DisplayName("Task 0167: the last label at the foot of the page before owns the first number at the top of the page")
    void labelOnThePageBefore() {
        PageWords before = PageWords.fromText("Notes\nThe borrower's date of birth follows");
        String text = "File, page 2\n04/05/1961";
        int at = text.indexOf("04/05/1961");
        Evidence e = OwnLabelRule.evidence(EntityType.DATE_OF_BIRTH, ValueShape.VALID, PageWords.fromText(text),
                ValuePlace.ofText(at, at + 10), false, before);
        assertEquals(new FoundLabel("date of birth", LabelPlace.PREVIOUS_PAGE, EntityType.DATE_OF_BIRTH), e.ownLabel());
        Evidence alone = OwnLabelRule.evidence(EntityType.DATE_OF_BIRTH, ValueShape.VALID, PageWords.fromText(text),
                ValuePlace.ofText(at, at + 10), false);
        assertEquals(null, alone.ownLabel(), "without the page before");
        // The last label on the page before is of another kind: nothing crosses.
        PageWords other = PageWords.fromText("Date of birth follows below\nReference number");
        assertEquals(null, OwnLabelRule.evidence(EntityType.DATE_OF_BIRTH, ValueShape.VALID, PageWords.fromText(text),
                ValuePlace.ofText(at, at + 10), false, other).ownLabel());
    }

    // -------------------------------------------------------------------------------------------- own label, D4

    @Test
    @DisplayName("DET-05: the label before the value on its row, filler between")
    void labelBeforeOnTheRow() {
        assertEquals(Outcome.cover("SSN"), eval(EntityType.SSN, "Borrower SSN: 412-55-7531", "412-55-7531"));
        assertEquals(Outcome.cover("Social Security No"),
                eval(EntityType.SSN, "Social Security No. 412-55-7531", "412-55-7531"));
        assertEquals(Decision.COVER, eval(EntityType.BANK_ACCOUNT_NUMBER, "Account No.: 004417733", "004417733").decision());
        assertEquals(Decision.COVER, eval(EntityType.CREDIT_SCORE, "Credit Score 712", "712").decision());
    }

    @Test
    @DisplayName("D4: a word that only contains a label is no label (\"score\" alone, \"Account Owner\")")
    void phrasesNotSubstrings() {
        assertEquals(Decision.DROP, eval(EntityType.CREDIT_SCORE, "Test score 712", "712").decision());
        assertEquals(Decision.DROP,
                eval(EntityType.BANK_ACCOUNT_NUMBER, "Account Owner\n8765550123", "8765550123").decision());
    }

    @Test
    @DisplayName("D4: no character distance: a label far away on another row does not own the value")
    void noCharacterDistance() {
        String page = "Applicant: J. Doe   SSN on file\nNotes were sent to J. Doe 412-55-7531 today";
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL, eval(EntityType.SSN, page, "412-55-7531").reason());
    }

    @Test
    @DisplayName("D4: the caption directly above (form field)")
    void captionAbove() {
        String page = "Date of Birth        Social Security Number\n07/17/1971           412-55-7531\n";
        assertEquals(Outcome.cover("Date of Birth"), eval(EntityType.DATE_OF_BIRTH, page, "07/17/1971"));
        assertEquals(Outcome.cover("Social Security Number"), eval(EntityType.SSN, page, "412-55-7531"));
    }

    @Test
    @DisplayName("DET-07 (E10): a column header further up, the cells between holding values")
    void columnHeader() {
        String page = "Name          Account Number     Balance\n"
                + "J. Doe        004417733          $1,200.00\n"
                + "R. Roe        009912345          $55.10\n";
        assertEquals(Decision.COVER, eval(EntityType.BANK_ACCOUNT_NUMBER, page, "009912345").decision());
        assertEquals(Decision.DROP, eval(EntityType.BANK_ACCOUNT_NUMBER, page, "1,200").decision());
    }

    @Test
    @DisplayName("DET-07: a column header read from word boxes on a slightly tilted scan")
    void columnHeaderFromBoxes() {
        // Header "SSN" at x 0.40; the values below drift right by a little each row (skew).
        String text = "SSN\n412-55-7531\n523-61-4410";
        List<TextSpan> spans = new ArrayList<>();
        spans.add(new TextSpan(0, 3, 0.400, 0.100, 0.040, 0.015, 0.95));
        spans.add(new TextSpan(4, 15, 0.403, 0.130, 0.110, 0.015, 0.95));
        spans.add(new TextSpan(16, 27, 0.406, 0.160, 0.110, 0.015, 0.95));
        PageWords page = PageWords.fromPageText(new PageText(1, 1000, 1400, text, spans));
        Outcome second = OwnLabelRule.evaluate(EntityType.SSN, page, ValuePlace.ofText(16, 27), TODAY);
        assertEquals(Outcome.cover("SSN"), second);
        Outcome byBox = OwnLabelRule.evaluate(EntityType.SSN, page, ValuePlace.ofBox(0.40, 0.155, 0.12, 0.025), TODAY);
        assertEquals(Outcome.cover("SSN"), byBox);
    }

    /** OCR words, one span per word, on one row at the given x positions. */
    private static PageWords ocrRow(String[] words, double[] lefts) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int i = 0; i < words.length; i++) {
            if (i > 0) text.append(' ');
            int start = text.length();
            text.append(words[i]);
            spans.add(new TextSpan(start, text.length(), lefts[i], 0.100, 0.012 * words[i].length(), 0.015, 0.95));
        }
        return PageWords.fromPageText(new PageText(1, 1000, 1400, text.toString(), spans));
    }

    @Test
    @DisplayName("Task 0188: a 9xx value is an ITIN under an ITIN or SSN label, never an SSN; as text and as a box")
    void itinLabelOwnForBoth() {
        assertEquals(Decision.COVER, eval(EntityType.ITIN, "ITIN 912-78-1234", "912-78-1234").decision());
        assertEquals(Decision.DROP, eval(EntityType.SSN, "ITIN 912-78-1234", "912-78-1234").decision());
        assertEquals(Decision.COVER, eval(EntityType.ITIN, "SSN 912-78-1234", "912-78-1234").decision());
        assertEquals(Decision.DROP, eval(EntityType.SSN, "SSN 912-78-1234", "912-78-1234").decision());
        assertEquals(Decision.DROP, eval(EntityType.ITIN, "SSN 512-78-1234", "512-78-1234").decision(),
                "an SSN under an SSN label is never an ITIN");
        PageWords page = ocrRow(new String[] {"ITIN", "912-78-1234"}, new double[] {0.10, 0.20});
        assertEquals(Decision.COVER,
                OwnLabelRule.evaluate(EntityType.ITIN, page, ValuePlace.ofBox(0.199, 0.099, 0.14, 0.017), TODAY)
                        .decision());
    }

    @Test
    @DisplayName("Queue A 19:42 (2): OCR marks around an SSN (\"| _535- 78-1205\") do not spoil its shape")
    void ocrMarksAroundAValue() {
        assertEquals(ValueShape.STRONG, OwnLabelRule.shapeOf(EntityType.SSN, "| _535- 78-1205", TODAY));
        assertEquals(ValueShape.STRONG, OwnLabelRule.shapeOf(EntityType.SSN, "_535- 78-1205", TODAY));
        PageWords page = ocrRow(new String[] {"Social", "Security", "No.", "|", "_535-", "78-1205"},
                new double[] {0.10, 0.19, 0.30, 0.36, 0.38, 0.46});
        Outcome outcome = OwnLabelRule.evaluate(EntityType.SSN, page, ValuePlace.ofBox(0.375, 0.099, 0.17, 0.017),
                TODAY);
        assertEquals(Decision.COVER, outcome.decision());
    }

    @Test
    @DisplayName("Routing (D3): a valid ABA check digit is strong, whatever its first two digits; labelled: covered")
    void routingWithAnUnusedRange() {
        // 151000001 and 361000008 pass the ABA check; v4's autopay forms carry such ranges (15, 36).
        assertEquals(ValueShape.STRONG, OwnLabelRule.shapeOf(EntityType.BANK_ROUTING_NUMBER, "021000021", TODAY));
        assertEquals(ValueShape.STRONG, OwnLabelRule.shapeOf(EntityType.BANK_ROUTING_NUMBER, "151000001", TODAY));
        assertEquals(ValueShape.NONE, OwnLabelRule.shapeOf(EntityType.BANK_ROUTING_NUMBER, "151000002", TODAY));
        assertEquals(Decision.COVER,
                eval(EntityType.BANK_ROUTING_NUMBER, "Routing Number 361000008", "361000008").decision());
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL,
                eval(EntityType.BANK_ROUTING_NUMBER, "Notes were filed 361000008", "361000008").reason());
    }

    @Test
    @DisplayName("A skewed scan line: the row is followed word by word, so a label far left on a sloping line still owns")
    void skewedLineFollowedWordByWord() {
        // v6 credit authorisation: the line rises about 0.002 per word; "Social" is 0.006 above the value's top.
        String[] words = {"born", "Social", "Security", "number", "ending", "in", "7531,"};
        double[] lefts = {0.215, 0.378, 0.421, 0.476, 0.527, 0.574, 0.590};
        double[] tops = {0.169, 0.163, 0.162, 0.160, 0.159, 0.158, 0.157};
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int i = 0; i < words.length; i++) {
            if (i > 0) text.append(' ');
            int start = text.length();
            text.append(words[i]);
            spans.add(new TextSpan(start, text.length(), lefts[i], tops[i], 0.008 * words[i].length(), 0.010, 0.95));
        }
        PageWords page = PageWords.fromPageText(new PageText(1, 1000, 1400, text.toString(), spans));
        int at = text.indexOf("7531");
        Evidence evidence = OwnLabelRule.evidence(EntityType.SSN, ValueShape.VALID, page, ValuePlace.ofText(at, at + 4),
                false);
        assertEquals("Social Security number", evidence.ownLabel().words());
    }

    @Test
    @DisplayName("Queue A 19:42 (3): no gap limit on a row: \"ITIN\" at 0.10 labels a value at 0.25 (D4, by position)")
    void noGapLimitOnARow() {
        PageWords page = ocrRow(new String[] {"ITIN", "912-78-1234"}, new double[] {0.10, 0.25});
        assertEquals(Decision.COVER,
                OwnLabelRule.evaluate(EntityType.ITIN, page, ValuePlace.ofBox(0.249, 0.099, 0.14, 0.017), TODAY)
                        .decision());
    }

    @Test
    @DisplayName("ID card field codes: \"3 DOB\", \"4d DLN\"; \"4a ISS\" and \"4b EXP\" are other dates (DET-11)")
    void idCardFieldCodes() {
        String page = "4d DLN 123456789\n3 DOB 03/09/1985\n4a ISS 05/01/2021  4b EXP 03/09/2029";
        Outcome dob = eval(EntityType.DATE_OF_BIRTH, page, "03/09/1985");
        assertEquals(Decision.COVER, dob.decision());
        assertEquals(Decision.COVER, eval(EntityType.DRIVERS_LICENSE_NUMBER, page, "123456789").decision());
        assertEquals(Decision.DROP, eval(EntityType.DATE_OF_BIRTH, page, "05/01/2021").decision());
        assertEquals(Decision.DROP, eval(EntityType.DATE_OF_BIRTH, page, "03/09/2029").decision());
    }

    @Test
    @DisplayName("A label in brackets right after the value: \"12-3456789 (EIN)\"")
    void bracketsAfter() {
        assertEquals(Decision.COVER, eval(EntityType.EIN, "Payer 12-3456789 (EIN)", "12-3456789").decision());
    }

    @Test
    @DisplayName("One label for a row of values: \"DOB 01/02/1980 03/04/1985\"")
    void oneLabelARowOfValues() {
        String page = "DOB 01/02/1980 03/04/1985";
        assertEquals(Decision.COVER, eval(EntityType.DATE_OF_BIRTH, page, "03/04/1985").decision());
    }

    // ----------------------------------------------------------------------------------------- kinds, E3, E4, D10

    @Test
    @DisplayName("DET-08 (E3): a written-out date of birth after \"born\"")
    void writtenOutBirthDate() {
        assertEquals(Outcome.cover("born"),
                eval(EntityType.DATE_OF_BIRTH, "The borrower was born December 9, 1989 in Ohio.", "December 9, 1989"));
        assertEquals(Decision.COVER,
                eval(EntityType.DATE_OF_BIRTH, "born on July 17, 1971", "July 17, 1971").decision());
    }

    @Test
    @DisplayName("DET-11: signing, issue and expiry dates are never a date of birth; an unlabelled date is dropped")
    void otherDates() {
        assertEquals(Decision.DROP, eval(EntityType.DATE_OF_BIRTH, "Date Signed: 03/09/1985", "03/09/1985").decision());
        assertEquals(Decision.DROP, eval(EntityType.DATE_OF_BIRTH, "Signed by J. Doe 03/09/1985", "03/09/1985").decision());
        assertEquals(Decision.DROP, eval(EntityType.DATE_OF_BIRTH, "Expiration Date 03/09/1985", "03/09/1985").decision());
    }

    @Test
    @DisplayName("DOB label, not a real date (month 13): a person, SHAPE_NOT_VALID")
    void invalidDateWithLabel() {
        assertEquals(Outcome.person(ReasonCode.SHAPE_NOT_VALID, "DOB"),
                eval(EntityType.DATE_OF_BIRTH, "DOB 13/45/1990", "13/45/1990"));
    }

    @Test
    @DisplayName("DET-06 (D3): an unlabelled issuable SSN goes to a person; an unlabelled account, licence, date is dropped")
    void strongAndWeakShapesWithoutLabel() {
        assertEquals(Outcome.person(ReasonCode.STRONG_SHAPE_NO_LABEL, null),
                eval(EntityType.SSN, "Notes: 412-55-7531", "412-55-7531"));
        assertEquals(Decision.DROP, eval(EntityType.BANK_ACCOUNT_NUMBER, "Notes: 34393009454", "34393009454").decision());
        assertEquals(Decision.DROP, eval(EntityType.PASSPORT_NUMBER, "Item AB1234567", "AB1234567").decision());
        assertEquals(Decision.DROP, eval(EntityType.DATE_OF_BIRTH, "Notes 03/09/1985", "03/09/1985").decision());
    }

    @Test
    @DisplayName("D10: a labelled SSN in any range is covered; an SSN shape under another label goes to a person")
    void ssnSpecialCases() {
        assertEquals(Decision.COVER, eval(EntityType.SSN, "SSN 666-12-3456", "666-12-3456").decision());
        assertEquals(Outcome.person(ReasonCode.OTHER_LABEL_CLAIMS, "Reference"),
                eval(EntityType.SSN, "Reference No. 412-55-7531", "412-55-7531"));
        assertEquals(Decision.DROP, eval(EntityType.SSN, "Form Reference 123-45-6789", "123-45-6789").decision());
    }

    @Test
    @DisplayName("0190: an owner or member number (\"Owner no.\", v6d-09) is the label of something else, never a card")
    void ownerAndMemberNumbersAreLabelsOfSomethingElse() {
        Outcome owner = eval(EntityType.CREDIT_CARD_NUMBER, "Owner no. (if known): 41135945650", "41135945650");
        assertEquals(Decision.DROP, owner.decision(), owner.toString());
        // A value that does fit a card (Luhn, issuer) under it is never dropped: a person decides (the leak guard).
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS, eval(EntityType.CREDIT_CARD_NUMBER, "Owner Number 4111111111111111",
                "4111111111111111").reason());
        assertEquals(Decision.DROP, eval(EntityType.BANK_ACCOUNT_NUMBER, "Member No. 34393009454", "34393009454").decision());
        // A name row's "Owner" alone is no label of something else: an SSN under its own label stays covered.
        assertEquals(Decision.COVER, eval(EntityType.SSN, "Owner SSN 412-55-7531", "412-55-7531").decision());
        assertEquals(Decision.COVER, eval(EntityType.CREDIT_CARD_NUMBER, "Owner Card Number 4111111111111111",
                "4111111111111111").decision());
    }

    @Test
    @DisplayName("DET-12: Ref, Trans, DD, Loan #, Member beside SSN- and account-shaped numbers")
    void labelsOfSomethingElse() {
        assertEquals(Decision.DROP, eval(EntityType.BANK_ACCOUNT_NUMBER, "Trans 0044177331", "0044177331").decision());
        assertEquals(Decision.DROP, eval(EntityType.DRIVERS_LICENSE_NUMBER, "5 DD 0044177331", "0044177331").decision());
        assertEquals(Decision.DROP, eval(EntityType.BANK_ACCOUNT_NUMBER, "Loan # 0044177331", "0044177331").decision());
        assertEquals(Decision.DROP, eval(EntityType.BANK_ACCOUNT_NUMBER, "Member Number 34393009454", "34393009454").decision());
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS, eval(EntityType.SSN, "Trace 412-55-7531", "412-55-7531").reason());
    }

    @Test
    @DisplayName("DET-14: a card number labelled \"Account Number\" is a card")
    void cardLabelledAccount() {
        assertEquals(Decision.COVER,
                eval(EntityType.CREDIT_CARD_NUMBER, "Account Number 4111 1111 1111 1111", "4111 1111 1111 1111").decision());
        assertEquals(Outcome.person(ReasonCode.STRONG_SHAPE_NO_LABEL, null),
                eval(EntityType.CREDIT_CARD_NUMBER, "Paid 4111 1111 1111 1111", "4111 1111 1111 1111"));
    }

    @Test
    @DisplayName("DET-15: routing: valid check digit with a label covered; without a label a person; invalid with a label a person")
    void routing() {
        assertEquals(Decision.COVER, eval(EntityType.BANK_ROUTING_NUMBER, "Routing Number 021000021", "021000021").decision());
        assertEquals(ReasonCode.STRONG_SHAPE_NO_LABEL,
                eval(EntityType.BANK_ROUTING_NUMBER, "Notes 021000021", "021000021").reason());
        assertEquals(ReasonCode.SHAPE_NOT_VALID,
                eval(EntityType.BANK_ROUTING_NUMBER, "ABA 021000022", "021000022").reason());
    }

    @Test
    @DisplayName("Masked values are no finding")
    void masked() {
        assertEquals(ValueShape.MASKED, OwnLabelRule.shapeOf(EntityType.SSN, "XXX-XX-1234", TODAY));
        assertEquals(ValueShape.MASKED, OwnLabelRule.shapeOf(EntityType.CREDIT_CARD_NUMBER, "XXXXXXXXXXXX1005", TODAY));
    }

    @Test
    @DisplayName("Low word confidence on a read page, own label and strong shape: covered (task 0193 A2; was a person)")
    void unsureCharacters() {
        String text = "SSN 412-55-7531";
        List<TextSpan> spans = List.of(new TextSpan(0, 3, 0.1, 0.1, 0.04, 0.015, 0.96),
                new TextSpan(4, 15, 0.15, 0.1, 0.11, 0.015, 0.31));
        PageWords page = PageWords.fromPageText(new PageText(1, 1000, 1400, text, spans));
        assertEquals(Outcome.cover("SSN"),
                OwnLabelRule.evaluate(EntityType.SSN, page, ValuePlace.ofText(4, 15), TODAY));
    }

    @Test
    @DisplayName("Two separate labels in the caption above, own and other: a person, TWO_LABELS_CLAIM")
    void twoLabels() {
        String page = "SSN / Ref\n412-55-7531";
        assertEquals(ReasonCode.TWO_LABELS_CLAIM, eval(EntityType.SSN, page, "412-55-7531").reason());
    }

    @Test
    @DisplayName("Own and other label printed as one phrase: the last word names the field, so \"SSN Ref\" is a reference")
    void onePhraseIsNamedByItsLastWord() {
        String page = "SSN Ref\n412-55-7531";
        assertEquals(ReasonCode.OTHER_LABEL_CLAIMS, eval(EntityType.SSN, page, "412-55-7531").reason());
    }
}
