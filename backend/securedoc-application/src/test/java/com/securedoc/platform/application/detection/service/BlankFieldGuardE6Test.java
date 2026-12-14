package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * E6 (owner, after task 0164): the OCR field guard on a strong label whose value OCR read as nothing. The page's ink
 * evidence decides: truly blank raises nothing, marks go to a person, and without the evidence the label is held.
 */
class BlankFieldGuardE6Test {

    private static final String TEXT = "Date of Birth:";
    private static final TextSpan LABEL = new TextSpan(0, 13, 0.19, 0.36, 0.14, 0.012, 0.96);
    private static final VisualRegion CHECKED = new VisualRegion(VisualRegionType.INK_CHECKED, 0, 0, 1, 1, 1.0);

    private final OcrSensitiveFieldSafetyPolicy policy = new OcrSensitiveFieldSafetyPolicy();

    private OcrSensitiveFieldSafetyPolicy.Evaluation guard(List<TextSpan> spans, List<VisualRegion> regions) {
        PageText page = new PageText(3, 612, 792, TEXT, spans, regions, ExtractionSource.OCR, 0.95);
        return policy.evaluate(Map.of(3, page), List.of(), Set.of(EntityType.DATE_OF_BIRTH));
    }

    @Test
    void withoutInkEvidenceABlankLabelIsHeldAsBefore() {
        var result = guard(List.of(LABEL), List.of());
        assertEquals(1, result.reviewSignals().size());
        assertNull(result.reviewSignals().getFirst().marks());
    }

    @Test
    void aCheckedPageWithNothingInTheFieldRaisesNothing() {
        var elsewhere = new VisualRegion(VisualRegionType.UNEXPLAINED_INK, 0.60, 0.80, 0.10, 0.03, 1.0);
        var result = guard(List.of(LABEL), List.of(CHECKED, elsewhere));
        assertEquals(List.of(), result.reviewSignals());
        assertEquals(1, result.blankFields());
    }

    @Test
    void unexplainedInkInTheFieldGoesToAPersonWithItsBox() {
        var marks = new VisualRegion(VisualRegionType.UNEXPLAINED_INK, 0.40, 0.355, 0.12, 0.02, 1.0);
        var result = guard(List.of(LABEL), List.of(CHECKED, marks));
        assertEquals(1, result.reviewSignals().size());
        var box = result.reviewSignals().getFirst().marks();
        assertNotNull(box);
        // From the field's start (just right of the label) over the marks.
        assertEquals(0.33, box.left(), 0.005);
        assertTrue(box.left() + box.width() >= 0.52 && box.top() <= 0.355, box.toString());
    }

    @Test
    void anOcrWordInTheFieldKeepsTheLabelHeld() {
        String text = TEXT + "\nLo3ss"; // a value OCR garbled, on a text line of its own
        var value = new TextSpan(14, 19, 0.42, 0.36, 0.06, 0.012, 0.40);
        PageText page = new PageText(3, 612, 792, text, List.of(LABEL, value), List.of(CHECKED), ExtractionSource.OCR,
                0.95);
        var result = policy.evaluate(Map.of(3, page), List.of(), Set.of(EntityType.DATE_OF_BIRTH));
        assertEquals(1, result.reviewSignals().size());
        assertNull(result.reviewSignals().getFirst().marks());
    }
}
