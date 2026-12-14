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
 * Task 0246 (P2; v6-16, v6d-19, v6-23, A's replays 6 Dec 03:20): the final check's model mostly writes a placeholder
 * for a value it sees covered ("XXXX-XX-XX", "redacted", nothing), so 0242's guard 4 (its characters are the covered
 * value) refused it. Characters without a digit pass guards 4 and 5; guards 1-3 still decide. Places as in the replays
 * (v6-16's box over the name row above, about a third of the cover inside; v6d-19's over the next row's field code).
 */
class Task0246PlaceholderOwnCoverTest {

    private static final String DOB = "08/12/1965";
    /** v6-16, 6 Dec 03:21: Find's cover over the date of birth. */
    private static final RedactionTarget COVER = RedactionTarget.of(1, 0.243, 0.260, 0.079, 0.018)
            .covering(new CoveredCharacters(DOB, EntityType.DATE_OF_BIRTH));
    /** v6-16: the model's box, over the row above (the name) and the cover's top third. */
    private static final BoundingBox ABOVE = BoundingBox.of(0.206, 0.236, 0.113, 0.030);

    private static VisionPageResult.Item item(String text, String label, BoundingBox box) {
        return new VisionPageResult.Item(Kind.DATE_OF_BIRTH, box, false, text, label);
    }

    private static PageText page(Object[]... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append((String) w[0]);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], (double) w[3], 0.014, 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    /** The finished page: the name row above inside the box, the label beside the cover. */
    private static PageText finished(Object[]... more) {
        List<Object[]> words = new ArrayList<>(List.of(new Object[] {"Rodney", 0.22, 0.240, 0.05},
                new Object[] {"Y,", 0.275, 0.240, 0.015}, new Object[] {"D.O.B.", 0.10, 0.262, 0.05}));
        words.addAll(List.of(more));
        return page(words.toArray(new Object[0][]));
    }

    private static boolean own(VisionPageResult.Item item, PageText words, RedactionTarget... covers) {
        return SecondCheck.onItsOwnCover(EntityType.DATE_OF_BIRTH, item, words, List.of(covers), 1);
    }

    @Test
    void v616APlaceholderOrNothingOnItsOwnCoverIsThatValue() {
        assertTrue(own(item("XXXX-XX-XX", "D.O.B.", ABOVE), finished(), COVER));
        assertTrue(own(item(null, "D.O.B.", ABOVE), finished(), COVER));
        assertTrue(own(item("redacted", "D.O.B.", ABOVE), finished(), COVER));
        assertTrue(own(item("█", "D.O.B.", ABOVE), finished(), COVER));
    }

    @Test
    void v6d19NothingWithAFieldCodeInTheBoxIsThatValue() {
        RedactionTarget card = RedactionTarget.of(1, 0.429, 0.187, 0.127, 0.024)
                .covering(new CoveredCharacters(DOB, EntityType.DATE_OF_BIRTH));
        BoundingBox tall = BoundingBox.of(0.347, 0.197, 0.209, 0.037);
        PageText words = page(new Object[] {"1", 0.36, 0.215, 0.01}, new Object[] {"RADCLIFFE", 0.375, 0.215, 0.08});
        assertTrue(own(item(null, "3 DOB", tall), words, card));
    }

    @Test
    void aReadableDigitInTheBoxIsStillHeld() {
        assertFalse(own(item("XXXX-XX-XX", "D.O.B.", ABOVE), finished(new Object[] {"03/04/1970", 0.25, 0.240, 0.07}),
                COVER), "a date readable in the box");
        assertFalse(own(item(null, "D.O.B.", ABOVE), finished(new Object[] {"4471", 0.25, 0.240, 0.03}), COVER),
                "a number that is no field code");
    }

    @Test
    void theCoveredValueReadableElsewhereIsStillHeld() {
        // Design chat 03:38: guard 5 runs with the covered finding's own value.
        assertFalse(own(item("XXXX-XX-XX", "D.O.B.", ABOVE), finished(new Object[] {DOB, 0.60, 0.70, 0.08}), COVER));
        assertFalse(own(item(null, "D.O.B.", ABOVE), finished(new Object[] {DOB, 0.60, 0.70, 0.08}), COVER));
        RedactionTarget noValue = RedactionTarget.of(1, 0.243, 0.260, 0.079, 0.018);
        assertFalse(own(item("XXXX-XX-XX", "D.O.B.", ABOVE), finished(), noValue), "a cover without its value: held");
    }

    @Test
    void theOtherGuardsStillHold() {
        RedactionTarget ssn = RedactionTarget.of(1, 0.243, 0.260, 0.079, 0.018)
                .covering(new CoveredCharacters(DOB, EntityType.SSN));
        assertFalse(own(item("XXXX-XX-XX", "D.O.B.", ABOVE), finished(), ssn), "another kind's cover");
        assertFalse(own(item("XXXX-XX-XX", "Phone", ABOVE), finished(), COVER), "no own label");
        assertFalse(own(item(null, null, ABOVE), finished(), COVER), "no label at all");
        assertFalse(own(item("XXXX-XX-XX", "D.O.B.", BoundingBox.of(0.300, 0.236, 0.100, 0.026)), finished(), COVER),
                "a box that barely touches the cover");
        assertFalse(own(item("XXXX-XX-XX", "D.O.B.", BoundingBox.of(0.60, 0.70, 0.1, 0.02)), finished(), COVER),
                "no cover under the box");
    }

    @Test
    void aValueWithADigitStillNeedsGuardsFourAndFive() {
        assertFalse(own(item("08/12/1966", "D.O.B.", ABOVE), finished(), COVER), "a different date: held, as in 0242");
        assertTrue(own(item(DOB, "D.O.B.", ABOVE), finished(), COVER), "the covered date: as in 0242");
    }
}
