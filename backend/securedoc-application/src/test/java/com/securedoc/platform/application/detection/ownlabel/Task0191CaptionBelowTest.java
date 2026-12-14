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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0191 (design chat 15:50, v6d-16): a caption printed directly below the line a value is written on labels it. A
 * signature block's "Date" makes a date there a signing date: not covered, not offered to a person. "Date of Birth" under
 * its line labels the date above it. Word places from the 0181 page replays of v6d-16 and v6b-02 (synthetic values).
 */
class Task0191CaptionBelowTest {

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
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 0.95));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static Outcome proposal(PageText page, String value) {
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluateProposal(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    /** v6d-16's signature block: the last line of the privacy text, the date on its line, the captions under it. */
    private static List<W> signatureBlock(String caption) {
        List<W> words = new ArrayList<>(List.of(
                new W("privacy", 0.5861, 0.7169, 0.0444, 0.0103),
                new W("notice", 0.6353, 0.7169, 0.0385, 0.0091),
                new W("apply.", 0.6775, 0.7169, 0.0369, 0.0103),
                new W("10/10/2026", 0.5652, 0.7467, 0.0733, 0.0091),
                new W("Applicant:", 0.0888, 0.7661, 0.0524, 0.0083),
                new W("Calvin", 0.1449, 0.7661, 0.0316, 0.0070),
                new W("Thibodeaux", 0.1802, 0.7653, 0.0615, 0.0079)));
        double left = 0.5561;
        for (String word : caption.split(" ")) {
            words.add(new W(word, left, 0.7661, 0.0060 * word.length(), 0.0066));
            left += 0.0060 * word.length() + 0.006;
        }
        return words;
    }

    @Test
    void v6d16ADateOnTheSignatureLineIsASigningDate() {
        Outcome date = proposal(page(signatureBlock("Date")), "10/10/2026");
        assertTrue(date.dropped(), "not covered and not offered to a person: " + date);
        Outcome signed = proposal(page(signatureBlock("Date signed")), "10/10/2026");
        assertTrue(signed.dropped(), String.valueOf(signed));
    }

    @Test
    void v6b02TheOwnersSigningDateAboveItsDateCaptionIsASigningDate() {
        // v6b-02 (typed rescission), as the 0191 replay recorded it: the owner signs on the left, the date on the right,
        // "Date" printed under it.
        List<W> words = List.of(
                new W("01/21/2026", 0.5728, 0.2998, 0.0769, 0.0116),
                new W("Owner:", 0.0964, 0.3068, 0.0415, 0.0081),
                new W("Hector", 0.1429, 0.3076, 0.0378, 0.0089),
                new W("Quintero", 0.1845, 0.3087, 0.0496, 0.0108),
                new W("Date", 0.5640, 0.3194, 0.0265, 0.0077));
        Outcome date = proposal(page(words), "01/21/2026");
        assertTrue(date.dropped(), String.valueOf(date));
        // The caption decides it: without "Date" under it the date is not dropped.
        assertFalse(proposal(page(words.subList(0, 4)), "01/21/2026").dropped());
    }

    @Test
    void aBirthCaptionBelowItsLineLabelsTheDateAbove() {
        PageText page = page(signatureBlock("Date of Birth"));
        int at = page.text().indexOf("10/10/2026");
        Outcome dob = OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + 10), TODAY);
        assertTrue(dob.covers(), String.valueOf(dob));
        assertEquals("Date of Birth", dob.labelWords());
    }

    @Test
    void withNoCaptionTheDateStillGoesToAPerson() {
        // Before 0191 the signing date went to a person; with nothing under its line it still does.
        List<W> words = new ArrayList<>(signatureBlock("Date"));
        words.removeIf(w -> w.text().equals("Date"));
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, proposal(page(words), "10/10/2026").reason());
    }

    @Test
    void aCellWithMoreThanACaptionOrTooFarDownIsNoCaption() {
        // The next field's label with its value under the date: no caption.
        List<W> withValue = new ArrayList<>(signatureBlock("Date"));
        withValue.add(new W("01/02/1990", 0.5900, 0.7661, 0.0600, 0.0066));
        assertFalse(proposal(page(withValue), "10/10/2026").dropped());
        // "Date" two lines further down is not this line's caption.
        List<W> far = new ArrayList<>(signatureBlock("Date"));
        far.replaceAll(w -> w.text().equals("Date") ? new W("Date", w.left(), 0.7900, w.width(), w.height()) : w);
        assertFalse(proposal(page(far), "10/10/2026").dropped());
    }

    @Test
    void aValueWithItsOwnLabelOnItsRowIsNotReadFromBelow() {
        PageText page = page(List.of(
                new W("DOB:", 0.10, 0.30, 0.03, 0.010),
                new W("01/05/1974", 0.15, 0.30, 0.07, 0.010),
                new W("Date", 0.15, 0.315, 0.025, 0.008)));
        int at = page.text().indexOf("01/05/1974");
        Outcome dob = OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + 10), TODAY);
        assertTrue(dob.covers(), String.valueOf(dob));
    }
}
