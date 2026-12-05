package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0189 (shared benchmark, Review causes): labels printed before the value on its row that the rule did not reach.
 * Word places as the 0181 page replays recorded them (synthetic values). (1) A table border "|" that OCR boxes thin and
 * off the row's centre stopped the row walk: v6d-25 "Bank ABA / Routing | 047917143", real-16 "Social Security No. |
 * 257-20-6916" and real-16 "Date of Birth 02/15/1988" past a border of the row below. (2) A label OCR read as one word,
 * its spaces lost: v6d-23 "SSN(orITIN) | 126-25-6342".
 */
class Task0189RowLabelsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    private record W(String text, double left, double top, double width, double height) {
    }

    private static PageText page(List<W> words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (W w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static Outcome evaluate(EntityType kind, PageText page, String value) {
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromPageText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void v6d25ABorderBoxedBelowTheRowNoLongerHidesTheRoutingLabel() {
        PageText page = page(List.of(
                new W("|", 0.0877, 0.2988, 0.0032, 0.0025),
                new W("Bank", 0.0947, 0.2860, 0.0326, 0.0079),
                new W("ABA", 0.1299, 0.2860, 0.0283, 0.0079),
                new W("/", 0.1626, 0.2847, 0.0037, 0.0091),
                new W("Routing", 0.1711, 0.2860, 0.0503, 0.0099),
                new W("|", 0.2829, 0.2946, 0.0032, 0.0066),
                new W("047917143", 0.2888, 0.2826, 0.0594, 0.0149)));
        Outcome routing = evaluate(EntityType.BANK_ROUTING_NUMBER, page, "047917143");
        assertTrue(routing.covers(), String.valueOf(routing));
        assertTrue(routing.labelWords().contains("Routing"), routing.labelWords());
    }

    @Test
    void real16AThinBorderBeforeTheSsnNoLongerHidesItsLabel() {
        PageText page = page(List.of(
                new W("Social", 0.1296, 0.2601, 0.0402, 0.0089),
                new W("Security", 0.1751, 0.2607, 0.0552, 0.0106),
                new W("No.", 0.2350, 0.2611, 0.0209, 0.0084),
                new W("|", 0.2661, 0.2542, 0.0016, 0.0008),
                new W("257-20-6916", 0.2697, 0.2542, 0.0862, 0.0162)));
        Outcome ssn = evaluate(EntityType.SSN, page, "257-20-6916");
        assertTrue(ssn.covers(), String.valueOf(ssn));
        assertEquals("Social Security No", ssn.labelWords());
    }

    @Test
    void real16ABorderOfTheRowBelowNoLongerHidesTheDateOfBirthLabel() {
        PageText page = page(List.of(
                new W("Date", 0.5298, 0.2420, 0.0295, 0.0084),
                new W("of", 0.5630, 0.2418, 0.0118, 0.0087),
                new W("Birth", 0.5795, 0.2419, 0.0274, 0.0088),
                new W("02/15/1988", 0.6421, 0.2335, 0.0756, 0.0215),
                new W("|", 0.6148, 0.2565, 0.0134, 0.0005),
                new W("(609)", 0.6344, 0.2562, 0.0451, 0.0172)));
        Outcome dob = evaluate(EntityType.DATE_OF_BIRTH, page, "02/15/1988");
        assertTrue(dob.covers(), String.valueOf(dob));
        assertEquals("Date of Birth", dob.labelWords());
    }

    @Test
    void aBorderNeverCarriesTheRowToALabelOnAnotherRow() {
        // The value's row has no label; a border boxed between it and the row below must not lead to that row's "SSN:".
        PageText page = page(List.of(
                new W("SSN:", 0.10, 0.3140, 0.03, 0.0100),
                new W("|", 0.20, 0.3080, 0.003, 0.0080),
                new W("126-25-6342", 0.25, 0.3000, 0.08, 0.0100)));
        Outcome ssn = evaluate(EntityType.SSN, page, "126-25-6342");
        assertFalse(ssn.covers(), String.valueOf(ssn));
    }

    @Test
    void v6d23ALabelReadAsOneWordIsStillItsLabel() {
        PageText page = page(List.of(
                new W("|", 0.5230, 0.2364, 0.0230, 0.0198),
                new W("SSN(orITIN)", 0.5529, 0.2417, 0.0872, 0.0112),
                new W("|", 0.7578, 0.2364, 0.0005, 0.0198),
                new W("126-25-6342", 0.7652, 0.2426, 0.0802, 0.0083)));
        Outcome ssn = evaluate(EntityType.SSN, page, "126-25-6342");
        assertTrue(ssn.covers(), String.valueOf(ssn));
        assertEquals("SSN(orITIN", ssn.labelWords());
    }

    /** real-21's ID card as OCR first read it: the small "DOB" label lost, the date's word with a mark before it. */
    private static List<W> real21(String title) {
        return List.of(
                new W("STATE", 0.2120, 0.1183, 0.0730, 0.0143),
                new W("OF", 0.2938, 0.1196, 0.0303, 0.0137),
                new W("FL", 0.3324, 0.1201, 0.0260, 0.0132),
                new W("-", 0.3667, 0.1277, 0.0033, 0.0025),
                new W(title.split(" ")[0], 0.3794, 0.1208, 0.0832, 0.0140),
                new W(title.split(" ")[1], 0.4719, 0.1218, 0.0966, 0.0146),
                new W("DL", 0.3997, 0.1703, 0.0178, 0.0081),
                new W("V661-160-28-721-3", 0.4648, 0.1696, 0.1420, 0.0166),
                new W("11/17/1990", 0.4594, 0.1972, 0.0869, 0.0116),
                new W("NAME", 0.3983, 0.2231, 0.0382, 0.0117));
    }

    @Test
    void real21TheCardsTitleAboveALabelledRowNoLongerClaimsTheDate() {
        PageText page = page(real21("DRIVER LICENSE"));
        int at = page.text().indexOf("11/17/1990");
        ValuePlace place = ValuePlace.ofText(at, at + 10);
        PageWords words = PageWords.fromPageText(page);
        // Before 0189 "DRIVER LICENSE" two rows up was the date's column header: another label, so the date was dropped.
        Outcome proposal = OwnLabelRule.evaluateProposal(EntityType.DATE_OF_BIRTH, words, place, TODAY);
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, proposal.reason(), String.valueOf(proposal));
        // The licence number keeps its own label on its row.
        assertTrue(evaluate(EntityType.DRIVERS_LICENSE_NUMBER, page, "V661-160-28-721-3").covers());
    }

    @Test
    void aHeaderOfTheValuesOwnKindStillCountsPastALabelledRow() {
        PageText page = page(real21("BIRTH DATE"));
        Outcome dob = evaluate(EntityType.DATE_OF_BIRTH, page, "11/17/1990");
        assertTrue(dob.covers(), String.valueOf(dob));
    }

    @Test
    void aGluedWordMustSpellAWholeLabelOfSeveralWords() {
        KindLabels.Phrase phrase = OwnLabelRule.gluedPhrase(new PageWord("SSN(orITIN)", 0, 11, 0, 0, 0.1, 0.01, 0.9));
        assertNotNull(phrase);
        assertTrue(phrase.kinds().contains(EntityType.SSN));
        assertNotNull(OwnLabelRule.gluedPhrase(new PageWord("DateofBirth:", 0, 12, 0, 0, 0.1, 0.01, 0.9)));
        assertNull(OwnLabelRule.gluedPhrase(new PageWord("SSN(or", 0, 6, 0, 0, 0.1, 0.01, 0.9)), "part of a phrase");
        assertNull(OwnLabelRule.gluedPhrase(new PageWord("SSNs(orITIN)", 0, 12, 0, 0, 0.1, 0.01, 0.9)), "one letter more");
        assertNull(OwnLabelRule.gluedPhrase(new PageWord("SSN", 0, 3, 0, 0, 0.1, 0.01, 0.9)), "one word is no glue");
        assertNull(OwnLabelRule.gluedPhrase(new PageWord("|", 0, 1, 0, 0, 0.1, 0.01, 0.9)));
    }
}
