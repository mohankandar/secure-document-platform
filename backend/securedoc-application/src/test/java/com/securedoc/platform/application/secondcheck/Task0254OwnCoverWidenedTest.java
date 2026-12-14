package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PdfRedactionPort.CoveredCharacters;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0254 (P6, P7; design chat 6 Dec 07:40; A's replays on {@code 6570e43f}, 05:51): two dates of birth 0246 left
 * held (final check, CHARACTERS_UNSURE). Places as in the replays; synthetic values.
 * <ul>
 *   <li>P6, v6-16's second applicant: the model's box ("XXXX-XX-XX", "D.O.B.") a row high over the cover, 23 % of the
 *   cover inside; read with the final check's margin, 46 %.</li>
 *   <li>P7, v6d-19's photo ID: the model's two-row box (no characters, "3 DOB") takes in the label, which OCR read as one
 *   word "3D0B": the field code glued to the kind's own label is a label, not a value's digit.</li>
 * </ul>
 */
class Task0254OwnCoverWidenedTest {

    private static final String DOB = "08/12/1965";

    private static PageText page(Object[]... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append((String) w[0]);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], (double) w[3], (double) w[4], 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static Object[] w(String text, double left, double top, double width, double height) {
        return new Object[] {text, left, top, width, height};
    }

    private static RedactionTarget cover(double left, double top, double width, double height, EntityType kind) {
        return RedactionTarget.of(1, left, top, width, height).covering(new CoveredCharacters(DOB, kind));
    }

    private static boolean own(String text, String label, BoundingBox box, PageText words, RedactionTarget cover) {
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.DATE_OF_BIRTH, box, false, text, label);
        return SecondCheck.onItsOwnCover(EntityType.DATE_OF_BIRTH, item, words, List.of(cover), 1);
    }

    // ------------------------------------------------------------------------------------ P6: v6-16's second applicant

    private static final RedactionTarget SECOND = cover(0.239, 0.382, 0.080, 0.018, EntityType.DATE_OF_BIRTH);
    private static final BoundingBox HIGH = BoundingBox.of(0.210, 0.364, 0.105, 0.022);

    private static PageText secondApplicant(Object[]... more) {
        List<Object[]> words = new ArrayList<>(List.of(w("D.O.B.", 0.15, 0.384, 0.05, 0.014),
                w("Co-Applicant", 0.15, 0.340, 0.08, 0.014)));
        words.addAll(List.of(more));
        return page(words.toArray(new Object[0][]));
    }

    @Test
    void v616TheSecondApplicantsBoxWithItsMarginIsOnItsCover() {
        assertTrue(own("XXXX-XX-XX", "D.O.B.", HIGH, secondApplicant(), SECOND));
        assertTrue(own(null, "D.O.B.", HIGH, secondApplicant(), SECOND));
    }

    @Test
    void theMarginNeverLetsAReadableValueGo() {
        // A number just outside the model's box, inside its margin: guard 3 now sees it, held.
        assertFalse(own("XXXX-XX-XX", "D.O.B.", HIGH, secondApplicant(w("4471", 0.304, 0.366, 0.026, 0.014)), SECOND),
                "a readable number in the margin");
        assertFalse(own("XXXX-XX-XX", "D.O.B.", HIGH, secondApplicant(w(DOB, 0.60, 0.70, 0.08, 0.014)), SECOND),
                "the covered date readable elsewhere");
        assertFalse(own("XXXX-XX-XX", "D.O.B.", BoundingBox.of(0.210, 0.350, 0.105, 0.022), secondApplicant(), SECOND),
                "a box a row higher still: too little of the cover even with the margin");
        assertFalse(own("XXXX-XX-XX", "D.O.B.", HIGH, secondApplicant(),
                cover(0.239, 0.382, 0.080, 0.018, EntityType.SSN)), "another kind's cover");
    }

    // ------------------------------------------------------------------------------------------ P7: v6d-19's photo ID

    private static final RedactionTarget CARD = cover(0.429, 0.187, 0.127, 0.024, EntityType.DATE_OF_BIRTH);
    private static final BoundingBox TWO_ROWS = BoundingBox.of(0.347, 0.197, 0.209, 0.037);

    private static PageText card(String label) {
        return page(w("4d", 0.353, 0.173, 0.016, 0.009), w("DLN", 0.374, 0.172, 0.028, 0.009),
                w(label, 0.353, 0.195, 0.042, 0.009), w("_.", 0.382, 0.224, 0.036, 0.009),
                w("RADCLIFFE", 0.440, 0.215, 0.118, 0.013));
    }

    @Test
    void v6d19TheLabelGluedToItsFieldCodeIsNoValue() {
        assertTrue(own(null, "3 DOB", TWO_ROWS, card("3D0B"), CARD));
        assertTrue(own(null, "3 DOB", TWO_ROWS, card("3DOB"), CARD), "read as letters");
    }

    @Test
    void anyOtherDigitIsStillHeld() {
        assertFalse(own(null, "3 DOB", TWO_ROWS, card("4dDLN"), CARD), "another kind's label glued to a code");
        assertFalse(own(null, "3 DOB", TWO_ROWS, card("3D0B1965"), CARD), "digits after the label");
        assertFalse(own(null, "3 DOB", TWO_ROWS, card("1965"), CARD), "a number");
        assertFalse(own("08/12/1966", "3 DOB", TWO_ROWS, card("3D0B"), CARD), "another date: held, as in 0242");
    }
}
