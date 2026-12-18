package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.CoveredCharacters;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Made-up values only. */
class StillReadableTest {

    /** A reading made of these words, side by side on one line, each 0.1 wide. */
    private static OcrPort.OcrPageOutput reading(String... words) {
        StringBuilder text = new StringBuilder();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        for (int i = 0; i < words.length; i++) {
            if (i > 0) text.append(' ');
            int start = text.length();
            text.append(words[i]);
            spans.add(new OcrPort.OcrTextSpan(start, text.length(), 0.05 + i * 0.11, 0.5, 0.1, 0.02, 0.9));
        }
        return new OcrPort.OcrPageOutput(text.toString(), spans, 0.9);
    }

    @Test
    void aCopyAsARunOfWordsIsCoveredOverThoseWords() {
        List<RedactionTarget> covers = StillReadable.covers(1,
                reading("Note:", "900", "12", "3456", "end"), Set.of("900123456"));

        assertEquals(1, covers.size());
        RedactionTarget c = covers.get(0);
        assertEquals(1, c.pageNumber());
        assertEquals(0.16, c.left(), 1e-9);
        assertEquals(0.48, c.left() + c.width(), 1e-9);
    }

    @Test
    void aCopyInsideALongerWordIsCoveredOverItsCharactersWithOneToSpare() {
        // 20 characters, the value at 4..12: the cover runs from character 3 to 13 of the word.
        List<RedactionTarget> covers = StillReadable.covers(2,
                reading("ID<<AB12345678<<<<<<"), Set.of("ab12345678"));

        assertEquals(1, covers.size());
        RedactionTarget c = covers.get(0);
        double each = 0.1 / 20;
        assertEquals(0.05 + 3 * each, c.left(), 1e-9);
        assertEquals(12 * each, c.width(), 1e-9);
    }

    @Test
    void aShortValueIsNotLookedForInsideAWord() {
        assertEquals(0, StillReadable.covers(1, reading("A1234567B"), Set.of("1234567")).size());
        assertEquals(1, StillReadable.covers(1, reading("x", "1234567", "y"), Set.of("1234567")).size());
    }

    @Test
    void aRunMustStartAndEndOnWholeWords() {
        assertEquals(0, StillReadable.covers(1, reading("91234", "5678"), Set.of("12345678")).size());
        assertEquals(0, StillReadable.covers(1, reading("other", "words"), Set.of("12345678")).size());
    }

    @Test
    void theValuesAreTakenFromTheTargetsInTheirComparedForm() {
        RedactionTarget withValue = new RedactionTarget(1, 0.1, 0.1, 0.1, 0.02, null,
                new CoveredCharacters("AB-123 456"));
        RedactionTarget tooShort = new RedactionTarget(1, 0.1, 0.2, 0.1, 0.02, null, new CoveredCharacters("A-1"));
        RedactionTarget none = new RedactionTarget(1, 0.1, 0.3, 0.1, 0.02);

        assertEquals(List.of("ab123456"), List.copyOf(StillReadable.coveredValues(List.of(withValue, tooShort, none))));
    }
}
