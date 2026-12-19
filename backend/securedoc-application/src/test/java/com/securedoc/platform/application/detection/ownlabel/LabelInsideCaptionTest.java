package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The caption over a value labels it when the kind's own label stands one letter off among the caption's other words,
 * as in a caption of several languages, and not only at the caption's end. Behind a switch, default off. Synthetic
 * values only.
 */
class LabelInsideCaptionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    /** Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default. */
    @BeforeEach
    void startOff() {
        OwnLabelRule.labelInsideCaption(false);
    }

    @AfterEach
    void switchOff() {
        OwnLabelRule.labelInsideCaption(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.LABEL_INSIDE_CAPTION_DEFAULT));
    }

    private static Outcome eval(String page, EntityType kind, String value) {
        int at = page.indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    private static final String SLIP_IN_THE_MIDDLE =
            "Name                 Geburtstag / Date off birth / Date de naissance\n"
            + "Kendra Szymanski     05/06/1990";

    @Test
    void aLabelOneLetterOffInTheMiddleOfACaptionOfSeveralLanguagesLabelsTheValue() {
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = eval(SLIP_IN_THE_MIDDLE, EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void switchedOffOnlyTheCaptionsEndIsLookedAt() {
        Outcome o = eval(SLIP_IN_THE_MIDDLE, EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aCaptionWithNoLabelOneLetterOffInItLabelsNothing() {
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = eval("Name                 Buchung / Date of booking / Date de réservation\n"
                + "Kendra Szymanski     05/06/1990", EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aValueWithoutAValidShapeIsNotCoveredByASlipInTheCaption() {
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = eval("Name                 Geburtstag / Date off birth / Date de naissance\n"
                + "Kendra Szymanski     05/06/0000", EntityType.DATE_OF_BIRTH, "05/06/0000");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void theCaptionsEndStillLabelsTheValueWithTheSwitchOff() {
        Outcome o = eval("Name                        Date of Bith\nKendra Szymanski            05/06/1990",
                EntityType.DATE_OF_BIRTH, "05/06/1990");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aLongerWordThatHoldsTheLabelIsNoLabelOneLetterOff() {
        // "Discovery" holds the card word "Discover" whole and one letter more: it is another word, not a slip of it
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = eval("Discovery file\n4111 1111 1111 1111\nexposed items", EntityType.CREDIT_CARD_NUMBER,
                "4111 1111 1111 1111");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    /**
     * A typed page with word boxes: each row's words at a one-letter space, each row starting at {@code left}; a word's
     * width is its length in letters. Rows one line apart.
     */
    private static Outcome evalBoxed(EntityType kind, String value, double[] lefts, String... rows) {
        double letter = 0.006;
        double height = 0.012;
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int r = 0; r < rows.length; r++) {
            if (r > 0) text.append('\n');
            double x = lefts[r];
            String[] words = rows[r].split(" ");
            for (int i = 0; i < words.length; i++) {
                if (i > 0) text.append(' ');
                int start = text.length();
                text.append(words[i]);
                double width = words[i].length() * letter;
                spans.add(new TextSpan(start, text.length(), x, 0.2 + r * 0.02, width, height, 0.9));
                x += width + letter;
            }
        }
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
        int at = page.text().indexOf(value);
        return OwnLabelRule.evaluate(kind, PageWords.fromPageText(page), ValuePlace.ofText(at, at + value.length()), TODAY);
    }

    @Test
    void aLabelOneLetterOffInsideASentenceLabelsNothing() {
        // running text is no caption: a misread label inside a sentence over a date does not cover it
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = evalBoxed(EntityType.DATE_OF_BIRTH, "08/27/2011", new double[] {0.08, 0.40, 0.08},
                "This control document holds no datc of birth or bank information and appears on this page.",
                "08/27/2011", "Purchaser: Spencer Szymanski");
        assertNotEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aTypedCaptionOfSeveralLanguagesIsNoSentence() {
        OwnLabelRule.labelInsideCaption(true);
        Outcome o = evalBoxed(EntityType.DATE_OF_BIRTH, "05/06/1990", new double[] {0.30, 0.30},
                "Geburtstag / Date off birth / Date de naissance", "05/06/1990");
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }

    @Test
    void aSlashGluedBetweenTheCaptionsLanguagesPartsThemToo() {
        // the reading may close the spaces round a slash; a split keeps each part as a word with its own place
        OwnLabelRule.labelInsideCaption(true);
        String text = "Name Geburtstag/Date off birth/Date de naissance\nKendra Szymanski 05/06/1990";
        List<PageWord> words = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[^\\s/]+|\\d+/\\d+/\\d+").matcher(text);
        int row = 0;
        while (m.find()) {
            if (text.lastIndexOf('\n', m.start()) >= 0) row = 1;
            boolean value = m.group().startsWith("05");
            double left = value ? 0.5 : (m.start() - (row == 1 ? text.indexOf('\n') + 1 : 0)) * 0.01;
            words.add(new PageWord(m.group(), m.start(), m.end(), left, 0.2 + row * 0.02,
                    (m.end() - m.start()) * 0.01, 0.012, 0.9));
        }
        String value = "05/06/1990";
        int at = text.indexOf(value);
        Outcome o = OwnLabelRule.evaluate(EntityType.DATE_OF_BIRTH, PageWords.placed(text, words),
                ValuePlace.ofText(at, at + value.length()), TODAY);
        assertEquals(Outcome.Decision.COVER, o.decision(), o.toString());
    }
}
