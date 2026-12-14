package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.ownlabel.OwnLabelRule;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import org.junit.jupiter.api.AfterEach;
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
 * Task 0393 (design chat 13 Dec 22:37; b1 rounds 192415 to 000103, ts1w-50's Kansas licence): the picture AI boxed the
 * document discriminator with its field code ("5 DD"); OCR read the code inside the box ("51", "DD"), so the page shows no
 * label beside the value and the item went to a person (LABEL_NOT_RECOGNISED), covered as a licence when accepted. With
 * the switch on, the model's label read inside the box rules it out as 0194 does when OCR missed the label. The page's
 * words as OCR read them on that page (made-up values).
 */
class Task0393VisionLabelInBoxTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final BoundingBox DD_BOX = BoundingBox.of(0.1300, 0.2150, 0.1470, 0.0190);
    private static final BoundingBox DLN_BOX = BoundingBox.of(0.1300, 0.1780, 0.1700, 0.0180);

    @AfterEach
    void off() {
        VisionFindings.labelInBox(false);
    }

    private static PageText page() {
        List<TextSpan> spans = new ArrayList<>();
        StringBuilder t = new StringBuilder();
        word(t, spans, "KANSAS", 0.1389, 0.1173, 0.1082, 0.0171, 1.0, null);
        word(t, spans, "DRIVER'S", 0.1385, 0.1582, 0.0835, 0.0133, 1.0, "\n");
        word(t, spans, "LICENSE", 0.2235, 0.1586, 0.0777, 0.0132, 1.0, " ");
        word(t, spans, "4d", 0.1357, 0.1809, 0.0188, 0.0121, 1.0, "\n");
        word(t, spans, "DLN", 0.1522, 0.1801, 0.0317, 0.0138, 1.0, " ");
        word(t, spans, "K97-61-7796", 0.1864, 0.1812, 0.1119, 0.0134, 1.0, " ");
        word(t, spans, "31", 0.1354, 0.2036, 0.0140, 0.0129, 0.5194, "\n");
        word(t, spans, "DOB", 0.1456, 0.2024, 0.0333, 0.0151, 1.0, " ");
        word(t, spans, "06/25/1965", 0.1809, 0.2039, 0.0969, 0.0142, 1.0, " ");
        word(t, spans, "51", 0.1352, 0.2259, 0.0151, 0.0141, 0.6308, "\n");
        word(t, spans, "DD", 0.1465, 0.2272, 0.0220, 0.0117, 1.0, " ");
        word(t, spans, "1503849256", 0.1721, 0.2253, 0.1082, 0.0171, 1.0, " ");
        return new PageText(1, 612, 792, t.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static void word(StringBuilder t, List<TextSpan> spans, String w, double l, double top, double width,
                             double h, double conf, String before) {
        if (before != null) t.append(before);
        int s = t.length();
        t.append(w);
        spans.add(new TextSpan(s, t.length(), l, top, width, h, conf));
    }

    private static VisionFindings.Decision decide(String text, String label, BoundingBox box) {
        VisionPageResult.Item item = new VisionPageResult.Item(VisionPageResult.Kind.GOVERNMENT_ID, box, false, text, label);
        return VisionFindings.decide(EntityType.DRIVERS_LICENSE_NUMBER, box, page(), false, TODAY,
                OwnLabelRule.LastFour.OFF, item);
    }

    @Test
    void ts1w50TheDiscriminatorUnderItsFieldCodeIsNoLicenceWithTheSwitchOn() {
        VisionFindings.Decision off = decide("1503849256", "5 DD", DD_BOX);
        assertNotNull(off, "off: a person, as in the rounds");
        assertEquals("LABEL_NOT_RECOGNISED", off.reason());
        VisionFindings.labelInBox(true);
        assertNull(decide("1503849256", "5 DD", DD_BOX), "on: ruled out by its own label, read in the box");
    }

    @Test
    void theLicenceNumberUnderItsOwnCodeIsNeverDropped() {
        VisionFindings.labelInBox(true);
        assertNotNull(decide("K97-61-7796", "4d DLN", DLN_BOX), "its own label: covered or a person, never dropped");
    }

    @Test
    void theLabelMustBeExactlyWhatStandsBeforeTheValue() {
        VisionPageResult.Item dd = new VisionPageResult.Item(VisionPageResult.Kind.GOVERNMENT_ID, DD_BOX, false,
                "1503849256", "5 DD");
        assertTrue(VisionFindings.labelThenValue("51 DD 1503849256", dd), "the field number read otherwise");
        assertFalse(VisionFindings.labelThenValue("DD 1503849256 X", dd), "the value is not last");
        assertFalse(VisionFindings.labelThenValue("DDX 1503849256", dd), "other letters before it");
        assertFalse(VisionFindings.labelThenValue("DD 99999 1503849256", dd),
                "another number between the code and the value (C's review): more than 2 digits");
        assertFalse(VisionFindings.labelThenValue("515 DD 1503849256", dd), "3 digits before: no field number");
        assertFalse(VisionFindings.labelThenValue("1503849256", dd), "no label in the box (0194's own case)");
        assertFalse(VisionFindings.labelThenValue("5 1503849256", new VisionPageResult.Item(
                VisionPageResult.Kind.GOVERNMENT_ID, DD_BOX, false, "1503849256", "5")), "a label without letters");
    }
}
