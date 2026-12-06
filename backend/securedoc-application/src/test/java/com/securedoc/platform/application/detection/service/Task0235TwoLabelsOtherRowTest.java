package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.detection.ownlabel.ReasonCode;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0235 (2) (owner 5 Dec 23:16; B's overnight benchmark, v6e-22 p1 and v6d's photo ID): on a licence card the
 * vision model boxed the document discriminator beside "5 DD" and gave it the label of the row above, "4d DL". The page
 * read "5 DD" exactly before the value (OTHER_LABEL, dropped), and 0229 (b) sent it to a person as TWO_LABELS_CLAIM,
 * who confirmed it. Where the page's other label is read exactly before the value on its row and the model's label words
 * stand exactly on another row, the page's label stands. Places as the replay of v6e-22 p1 (1275 x 1650); made-up values.
 */
class Task0235TwoLabelsOtherRowTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    private static final String DL = "T64102275";
    private static final String DD = "84622301";

    private record W(String text, int left, int top, int width) {
    }

    private static PageText card(String ddLabelFirst, String ddLabelSecond) {
        List<W> words = List.of(
                new W("4d", 450, 284, 22), new W("DL", 477, 284, 22), new W(DL, 560, 280, 140),
                new W("BIRTH", 450, 322, 50), new W("DATE", 505, 322, 42), new W("04/11/1979", 560, 318, 140),
                new W("1", 450, 359, 10), new W("FAIRBROTHER", 560, 355, 190),
                new W("ISS", 450, 511, 30), new W("05/23/2023", 560, 507, 134),
                new W("4b", 450, 549, 20), new W("EXP", 474, 549, 38), new W("01/05/2031", 560, 545, 134),
                new W(ddLabelFirst, 450, 663, 10), new W(ddLabelSecond, 465, 663, 26), new W(DD, 560, 659, 150));
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        int top = -1;
        for (W w : words) {
            if (!text.isEmpty()) text.append(Math.abs(w.top() - top) < 8 ? " " : "\n");
            top = w.top();
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left() / 1275.0, w.top() / 1650.0, w.width() / 1275.0,
                    20 / 1650.0, 0.95));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    /** The model's box on the discriminator (v6e-22: left 0.437, top 0.399). */
    private static final BoundingBox DD_BOX = BoundingBox.of(0.437, 0.397, 0.125, 0.017);

    private static VisionFindings.Decision twoLabels(PageText page, String modelLabel) {
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.GOVERNMENT_ID, DD_BOX, false, DD, modelLabel);
        return VisionFindings.ownLabelOverAnother(EntityType.DRIVERS_LICENSE_NUMBER, DD_BOX, page, false,
                TODAY, OwnLabelRule.LastFour.OFF, item);
    }

    @Test
    void theModelTakingTheRowAboveItsLabelIsNoClaim() {
        // The red side: before 0235 this was TWO_LABELS_CLAIM ("5 DD"), to a person.
        assertNull(twoLabels(card("5", "DD"), "4d DL"));
    }

    @Test
    void aModelLabelThePageShowsNowhereStillClaims() {
        // Nothing on the page says the model mixed two rows: two readers name two labels, a person decides (0229 (b)).
        VisionFindings.Decision d = twoLabels(card("5", "DD"), "DL No");
        assertNotNull(d);
        assertEquals(ReasonCode.TWO_LABELS_CLAIM.name(), d.reason());
    }

    @Test
    void theLabelsRowIsFoundWholeAndOnlyOnAnotherRow() {
        var words = com.securedoc.platform.application.detection.ownlabel.PageWords.fromPageText(card("5", "DD"));
        var value = words.wordsAt(com.securedoc.platform.application.detection.ownlabel.ValuePlace.ofBox(
                DD_BOX.left(), DD_BOX.top(), DD_BOX.width(), DD_BOX.height()));
        assertEquals(true, OwnLabelRule.labelOnAnotherRow(words, "4d DL", value));
        assertEquals(true, OwnLabelRule.labelOnAnotherRow(words, "(4d) dl:", value), "marks and case ignored");
        assertEquals(false, OwnLabelRule.labelOnAnotherRow(words, "5 DD", value), "the value's own row");
        assertEquals(false, OwnLabelRule.labelOnAnotherRow(words, "DL 4d", value), "not in that order");
        assertEquals(false, OwnLabelRule.labelOnAnotherRow(words, "DL No", value));
        // The page's label for the value: on its own row, directly before it, read as itself.
        assertEquals(true, OwnLabelRule.labelBeforeOnRow(words, "DD", value));
        assertEquals(false, OwnLabelRule.labelBeforeOnRow(words, "DL", value), "another row's label");
    }

    @Test
    void aFieldCodeGluedToTheLabelAsOcrReadsItIsTheSame() {
        // v6e-22 as OCR read it: "5DD", one word.
        PageText glued = card("", "5DD");
        assertNull(twoLabels(glued, "4d DL"));
    }
}
