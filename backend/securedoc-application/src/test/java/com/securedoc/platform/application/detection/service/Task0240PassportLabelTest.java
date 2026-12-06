package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0240 (P1): the parts of {@link VisionFindings#passportByLabel} and {@link VisionFindings#mrzSecondLineStartOn}
 * that the final check's reading does not show on its own. Synthetic values; places as on v6e-30's page.
 */
class Task0240PassportLabelTest {

    private static final String NUMBER = "530184276";
    private static final BoundingBox PRINTED = BoundingBox.of(0.351, 0.181, 0.101, 0.016);

    @Test
    void theModelsLabelNamesOnlyAPassport() {
        assertTrue(OcrLabelBinding.namesOnlyAPassport("Passport No."));
        assertTrue(OcrLabelBinding.namesOnlyAPassport("PASSPORT NUMBER"));
        assertTrue(OcrLabelBinding.namesOnlyAPassport("Passport#"));
        assertTrue(OcrLabelBinding.namesOnlyAPassport("Aassport Ao."), "OCR's one-letter misreads");
        assertFalse(OcrLabelBinding.namesOnlyAPassport("Passport / DL No."));
        assertFalse(OcrLabelBinding.namesOnlyAPassport("Passport Card No."));
        assertFalse(OcrLabelBinding.namesOnlyAPassport("ID No."));
        assertFalse(OcrLabelBinding.namesOnlyAPassport("No."));
        assertFalse(OcrLabelBinding.namesOnlyAPassport(null));
        assertFalse(OcrLabelBinding.namesOnlyAPassport("Passerby No."), "two letters off");
    }

    @Test
    void thePageLabelAboveOrLeft() {
        assertTrue(VisionFindings.passportByLabel(id(NUMBER, "Passport No."), PRINTED, above("Passport", "No.")));
        assertTrue(VisionFindings.passportByLabel(id(NUMBER, "Passport No."), PRINTED,
                new Page().word("Passport", 0.24, 0.184, 0.05, 0.014).word("No.", 0.30, 0.184, 0.02, 0.014)
                        .word(NUMBER, 0.352, 0.184, 0.097, 0.014).build()), "on its row, left of it");
        assertFalse(VisionFindings.passportByLabel(id(NUMBER, "DL No."), PRINTED, above("DL", "No.")), "a licence label");
        assertFalse(VisionFindings.passportByLabel(id(NUMBER, "Passport No."), PRINTED, above("License", "No.")),
                "the page names a licence");
        assertFalse(VisionFindings.passportByLabel(id(NUMBER, "Passport No."), PRINTED,
                new Page().word(NUMBER, 0.352, 0.184, 0.097, 0.014).build()), "no label on the page");
        assertFalse(VisionFindings.passportByLabel(id(NUMBER, "Passport No."), PRINTED,
                new Page().word("Passport", 0.353, 0.100, 0.049, 0.010).word(NUMBER, 0.352, 0.184, 0.097, 0.014)
                        .build()), "a label far above: not this value's");
        assertFalse(VisionFindings.passportByLabel(new VisionPageResult.Item(Kind.SSN, PRINTED, false, NUMBER,
                "Passport No."), PRINTED, above("Passport", "No.")), "another kind");
    }

    @Test
    void mrzRowStart() {
        PageText rows = new Page().word("P<USAHOLLOWAY<<JORDAN<K<<<<<<<<<<<<<<<<<<<<<", 0.120, 0.445, 0.621, 0.014)
                .word(NUMBER + "4USA", 0.119, 0.472, 0.184, 0.017)
                .word("8203145M3105079<<<<<<<<<<<<<<02", 0.312, 0.469, 0.429, 0.021).build();
        assertTrue(VisionFindings.mrzSecondLineStartOn(id(NUMBER + "USA", null), rows));
        assertTrue(VisionFindings.mrzSecondLineStartOn(id(NUMBER + "4USA", null), rows));
        assertFalse(VisionFindings.mrzSecondLineStartOn(id(NUMBER + "5USA", null), rows), "another check digit");
        assertFalse(VisionFindings.mrzSecondLineStartOn(id(NUMBER, null), rows), "the number alone is found as a word");
        assertFalse(VisionFindings.mrzSecondLineStartOn(id("8203145M3105079", null), rows), "not the row's start");
    }

    private static PageText above(String labelWord, String noWord) {
        return new Page().word(labelWord, 0.353, 0.172, 0.049, 0.010).word(noWord, 0.407, 0.173, 0.017, 0.007)
                .word(NUMBER, 0.352, 0.184, 0.097, 0.014).build();
    }

    private static VisionPageResult.Item id(String text, String label) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, PRINTED, false, text, label);
    }

    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double width, double height) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, height, 0.9));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
