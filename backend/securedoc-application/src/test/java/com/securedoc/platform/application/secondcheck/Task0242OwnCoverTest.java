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
 * Task 0242 (design chat 6 Dec 01:35, A's cause 6; B's round on 0235+0236, 5 cases held CHARACTERS_UNSURE by the final
 * check): the final check's vision item for a date of birth Find already covered, its box a row higher than the cover
 * (v6-16) or two rows tall over the next row's field code "1" (v6d-19), so 0197's "half the cover inside" did not take it.
 * It is that covered value, not a hold, only when all five guards hold. Places as in the replays; synthetic values.
 */
class Task0242OwnCoverTest {

    private static final String DOB = "08/12/1965";
    /** v6-16: Find's cover over the date of birth. */
    private static final RedactionTarget COVER = RedactionTarget.of(1, 0.239, 0.382, 0.080, 0.018)
            .covering(new CoveredCharacters(DOB, EntityType.DATE_OF_BIRTH));
    /** v6-16: the model's box, about a row higher (a third of the cover inside). */
    private static final BoundingBox SHIFTED = BoundingBox.of(0.210, 0.366, 0.106, 0.022);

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

    /** The finished page: the label beside the cover, the cover itself without words, other rows. */
    private static PageText finished(Object[]... more) {
        List<Object[]> words = new ArrayList<>(List.of(new Object[] {"D.O.B.", 0.15, 0.384, 0.05},
                new Object[] {"Applicant", 0.15, 0.30, 0.07}, new Object[] {"Smith", 0.23, 0.30, 0.05}));
        words.addAll(List.of(more));
        return page(words.toArray(new Object[0][]));
    }

    private static boolean own(VisionPageResult.Item item, PageText words, RedactionTarget... covers) {
        return SecondCheck.onItsOwnCover(EntityType.DATE_OF_BIRTH, item, words, List.of(covers), 1);
    }

    @Test
    void v616TheShiftedBoxOnItsOwnCoverIsThatValue() {
        assertTrue(own(item(DOB, "D.O.B.", SHIFTED), finished(), COVER));
        assertTrue(own(item("08-12-1965", "D.O.B.", SHIFTED), finished(), COVER), "the same date, other separators");
    }

    @Test
    void v6d19AFieldCodeInTheBoxIsNoValue() {
        // Two rows tall: the cover's row and the next, whose "1 RADCLIFFE" has a field code digit.
        RedactionTarget card = RedactionTarget.of(1, 0.438, 0.191, 0.111, 0.017)
                .covering(new CoveredCharacters(DOB, EntityType.DATE_OF_BIRTH));
        BoundingBox tall = BoundingBox.of(0.347, 0.197, 0.209, 0.037);
        PageText words = page(new Object[] {"3", 0.30, 0.193, 0.01}, new Object[] {"DOB", 0.31, 0.193, 0.03},
                new Object[] {"1", 0.36, 0.215, 0.01}, new Object[] {"RADCLIFFE", 0.375, 0.215, 0.08});
        assertTrue(own(item(DOB, "3 DOB", tall), words, card));
    }

    @Test
    void aReadableDateInTheBoxIsHeld() {
        assertFalse(own(item(DOB, "D.O.B.", SHIFTED), finished(new Object[] {"03/04/1970", 0.22, 0.368, 0.07}), COVER));
    }

    @Test
    void anotherKindsCoverIsHeld() {
        RedactionTarget ssn = RedactionTarget.of(1, 0.239, 0.382, 0.080, 0.018)
                .covering(new CoveredCharacters(DOB, EntityType.SSN));
        assertFalse(own(item(DOB, "D.O.B.", SHIFTED), finished(), ssn));
        RedactionTarget unknown = RedactionTarget.of(1, 0.239, 0.382, 0.080, 0.018);
        assertFalse(own(item(DOB, "D.O.B.", SHIFTED), finished(), unknown), "a cover without its value: held");
    }

    @Test
    void noOwnLabelIsHeld() {
        assertFalse(own(item(DOB, "Phone", SHIFTED), finished(), COVER));
        assertFalse(own(item(DOB, null, SHIFTED), finished(), COVER));
    }

    @Test
    void anotherDateThanTheCoveredOneIsHeld() {
        assertFalse(own(item("08/12/1966", "D.O.B.", SHIFTED), finished(), COVER));
        // Task 0246 (P2) changed these two on purpose: characters without a digit are a placeholder, no value; with
        // guards 1-3 holding, the item is that covered value (Task0246PlaceholderOwnCoverTest).
        assertTrue(own(item("REDACTED", "D.O.B.", SHIFTED), finished(), COVER), "a placeholder: the covered value");
        assertTrue(own(item(null, "D.O.B.", SHIFTED), finished(), COVER), "no characters: the covered value");
    }

    @Test
    void theSameDateReadableElsewhereIsHeld() {
        assertFalse(own(item(DOB, "D.O.B.", SHIFTED), finished(new Object[] {DOB, 0.60, 0.70, 0.08}), COVER));
    }

    @Test
    void aBoxThatBarelyTouchesTheCoverIsHeld() {
        // Under a quarter of the cover's area inside and under half its height in the box's row band.
        BoundingBox touching = BoundingBox.of(0.300, 0.360, 0.100, 0.024);
        assertFalse(own(item(DOB, "D.O.B.", touching), finished(), COVER));
    }
}
