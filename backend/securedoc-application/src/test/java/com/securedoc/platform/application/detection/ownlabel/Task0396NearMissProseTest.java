package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0396 (design chat 14 Dec 00:42 (2), signing dates covered as a date of birth; ts1w-12's rescission notice, round
 * 051656 and A's replay): the notice's control sentence "... no Social Security number, datc of birth or bank information
 * appcars on this pagc." stands right above the purchaser's signing date. OCR's "datc of birth" is a near miss of the
 * date of birth's label (0229), so the date went to a person (LABEL_NOT_RECOGNISED) and, as proposed, was covered. With
 * the switch on, a misread label in running text labels no value another label claims; a misread label standing alone,
 * or a value with no other label, still goes to a person. Word boxes
 * from the python reading of that page; the date is synthetic.
 */
class Task0396NearMissProseTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @AfterEach
    void reset() {
        OwnLabelRule.nearMissProse(false);
    }

    private record W(String text, double left, double top, double width, double height) {
    }

    private static final List<W> SENTENCE = List.of(new W("THIS", 0.0856, 0.2843, 0.0353, 0.0145),
            new W("IS", 0.1198, 0.2851, 0.0150, 0.0128), new W("A", 0.1321, 0.2851, 0.0166, 0.0128),
            new W("CONTROL", 0.1460, 0.2843, 0.0674, 0.0136), new W("DOCUMENT:", 0.2118, 0.2851, 0.0861, 0.0128),
            new W("no", 0.2952, 0.2860, 0.0214, 0.0120), new W("Social", 0.3155, 0.2843, 0.0417, 0.0136),
            new W("Security", 0.3572, 0.2851, 0.0545, 0.0149), new W("number,", 0.4102, 0.2851, 0.0583, 0.0128),
            new W("datc", 0.4684, 0.2843, 0.0342, 0.0145), new W("of", 0.5000, 0.2851, 0.0187, 0.0128),
            new W("birth", 0.5166, 0.2843, 0.0364, 0.0136), new W("or", 0.5508, 0.2872, 0.0187, 0.0107),
            new W("bank", 0.5684, 0.2843, 0.0364, 0.0136), new W("information", 0.6037, 0.2843, 0.0781, 0.0145),
            new W("appcars", 0.6818, 0.2860, 0.0556, 0.0140), new W("on", 0.7353, 0.2872, 0.0214, 0.0107),
            new W("this", 0.7551, 0.2843, 0.0305, 0.0145), new W("pagc.", 0.7818, 0.2860, 0.0406, 0.0140));
    private static final W DATE = new W("08/27/2011", 0.5620, 0.3145, 0.0797, 0.0128);
    private static final List<W> SIGNATURE = List.of(new W("Purchaser:", 0.0866, 0.3331, 0.0620, 0.0128),
            new W("Spencer", 0.1460, 0.3331, 0.0481, 0.0136), new W("Szymanski", 0.1930, 0.3331, 0.0594, 0.0136),
            new W("Date", 0.5545, 0.3331, 0.0316, 0.0136));

    private static Outcome evaluate(List<W> above) {
        List<List<W>> rows = List.of(above, List.of(DATE), SIGNATURE);
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (List<W> row : rows) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) text.append(' ');
                W w = row.get(i);
                int start = text.length();
                text.append(w.text());
                spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 0.9));
            }
        }
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        int at = page.text().indexOf(DATE.text());
        return OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + DATE.text().length()), TODAY);
    }

    @Test
    void offTheSentencesMisreadLabelSendsTheSigningDateToAPerson() {
        Outcome outcome = evaluate(SENTENCE);
        assertEquals(Outcome.Decision.PERSON, outcome.decision(), outcome.toString());
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, outcome.reason());
    }

    @Test
    void onAMisreadLabelInRunningTextLabelsNoValue() {
        OwnLabelRule.nearMissProse(true);
        assertEquals(Outcome.Decision.DROP, evaluate(SENTENCE).decision());
    }

    @Test
    void onAMisreadLabelStandingAloneStillGoesToAPerson() {
        OwnLabelRule.nearMissProse(true);
        List<W> header = List.of(new W("Datc", 0.5620, 0.2843, 0.0342, 0.0145), new W("of", 0.5990, 0.2851, 0.0187, 0.0128),
                new W("Hirth", 0.6210, 0.2843, 0.0364, 0.0136));
        Outcome outcome = evaluate(header);
        assertEquals(Outcome.Decision.PERSON, outcome.decision(), outcome.toString());
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, outcome.reason());
    }

    @Test
    void onAValueNoOtherLabelClaimsKeepsItsPerson() {
        OwnLabelRule.nearMissProse(true);
        List<W> noCaption = SENTENCE;
        Outcome outcome = evaluateWithout(noCaption);
        assertEquals(Outcome.Decision.PERSON, outcome.decision(), outcome.toString());
        assertEquals(ReasonCode.LABEL_NOT_RECOGNISED, outcome.reason());
    }

    /** As {@link #evaluate}, the signature row without its "Date" caption: nothing else claims the date. */
    private static Outcome evaluateWithout(List<W> above) {
        List<W> signature = SIGNATURE.subList(0, 3);
        List<List<W>> rows = List.of(above, List.of(DATE), signature);
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (List<W> row : rows) {
            if (!text.isEmpty()) text.append('\n');
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) text.append(' ');
                W w = row.get(i);
                int start = text.length();
                text.append(w.text());
                spans.add(new TextSpan(start, text.length(), w.left(), w.top(), w.width(), w.height(), 0.9));
            }
        }
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        int at = page.text().indexOf(DATE.text());
        return OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + DATE.text().length()), TODAY);
    }

    @Test
    void foundWordsAreTheWordsThatReadTheLabel() {
        List<PageWord> words = PageWords.fromPageText(new PageText(1, 612, 792, "no datc of birth or",
                List.of(new TextSpan(0, 2, 0.1, 0.1, 0.02, 0.01, 0.9), new TextSpan(3, 7, 0.13, 0.1, 0.03, 0.01, 0.9),
                        new TextSpan(8, 10, 0.17, 0.1, 0.02, 0.01, 0.9), new TextSpan(11, 16, 0.2, 0.1, 0.04, 0.01, 0.9),
                        new TextSpan(17, 19, 0.25, 0.1, 0.02, 0.01, 0.9)), ExtractionSource.OCR, 0.9)).words();
        assertEquals(3, OwnLabelRule.foundWords(words, "datc of birth").size());
        assertEquals(0, OwnLabelRule.foundWords(words, "date of birth").size());
    }
}
