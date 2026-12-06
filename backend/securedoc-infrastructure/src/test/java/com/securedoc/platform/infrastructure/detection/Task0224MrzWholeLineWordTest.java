package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.service.FindingLocationMapper;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.FindingLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0224 (design chat 5 Dec 08:20): docTR reads a passport's MRZ line as one word. On a line not read as 44
 * characters the date of birth is unsure, and its box was that whole word, so accepting it covered the passport number
 * too (round 9 proof 2, two passports). Now the date is boxed by its share of the word, widened by the count error; a
 * box that would reach the number or the sex: no box, a person places it. Synthetic values; each character is 0.01 of
 * the page wide, from 0.05.
 */
class Task0224MrzWholeLineWordTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** 28 fixed characters (number, check, nationality, date of birth, check, sex, expiry, check), then fillers. */
    private static final String FIXED = "A725561213USA6907020F3101012";

    private static String line(int characters) {
        return FIXED + "<".repeat(characters - FIXED.length() - 2) + "02";
    }

    private static String passport(String mrzLine) {
        return "PASSPORT\nSurname: SAMPLE Given names: DANA\n"
                + "P<USASAMPLE<<DANA<<<<<<<<<<<<<<<<<<<<<<<<<<<<\n" + mrzLine + "\n";
    }

    /** One span per space-separated word, 0.01 a character, a row 0.03 high per line. */
    private static List<TextSpan> words(String text) {
        List<TextSpan> spans = new ArrayList<>();
        int lineStart = 0;
        int row = 0;
        for (String l : text.split("\n", -1)) {
            int i = 0;
            while (i < l.length()) {
                if (l.charAt(i) == ' ') { i++; continue; }
                int j = i;
                while (j < l.length() && l.charAt(j) != ' ') j++;
                spans.add(new TextSpan(lineStart + i, lineStart + j, 0.05 + i * 0.01, 0.05 + row * 0.03,
                        (j - i) * 0.01, 0.02, 0.9));
                i = j;
            }
            lineStart += l.length() + 1;
            row++;
        }
        return spans;
    }

    private DetectedEntity mrzValue(String text, String mrzLine, String kind) {
        int at = text.indexOf(mrzLine);
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals(kind) && e.startOffset() >= at).findFirst().orElseThrow();
    }

    private static Optional<FindingLocation.BoundingBox> box(String text, DetectedEntity e) {
        return FindingLocationMapper.resolveBoundingBox(new PageText(1, 1000, 1000, text, words(text)),
                e.startOffset(), e.endOffset(), e.detectorName());
    }

    @Test
    @DisplayName("DET-11: a 45- or 43-character whole-line word: the unsure date is boxed by its share of 44 printed characters, widened by one, clear of the number and the sex")
    void anUnsureDateInAWholeLineWordIsBoxedByItsWidenedShare() {
        for (int characters : new int[] {43, 45}) {
            String mrz = line(characters);
            String text = passport(mrz);
            DetectedEntity dob = mrzValue(text, mrz, "DATE_OF_BIRTH");
            assertEquals("690702", text.substring(dob.startOffset(), dob.endOffset()));
            assertEquals("CHARACTERS_UNSURE", dob.reasonCode(), characters + ": a person checks it");
            assertEquals(SensitiveDataDetectionPort.MRZ_DETECTOR, dob.detectorName());
            FindingLocation.BoundingBox b = box(text, dob).orElseThrow();
            double pitch = characters * 0.01 / 44;  // the word is the printed line: 44 characters
            assertEquals(0.05 + 12 * pitch - 0.002, b.left(), 1e-9, characters + ": from character 13");
            assertEquals(0.05 + 20 * pitch, b.left() + b.width(), 1e-9, characters + ": to character 20, the pad held");
            assertTrue(b.left() > 0.05 + 10 * pitch, characters + ": the number and its check digit stay clear");
            assertTrue(b.left() + b.width() <= 0.05 + 20 * pitch + 1e-12, characters + ": the sex stays clear");
        }
    }

    @Test
    @DisplayName("DET-11: a 46- or 42-character whole-line word: the widened date would reach the number or the sex, so a person places it (no box)")
    void aCountErrorOfTwoLeavesThePlaceToAPerson() {
        for (int characters : new int[] {42, 46}) {
            String mrz = line(characters);
            String text = passport(mrz);
            DetectedEntity dob = mrzValue(text, mrz, "DATE_OF_BIRTH");
            assertEquals("CHARACTERS_UNSURE", dob.reasonCode());
            assertEquals(Optional.empty(), box(text, dob), characters + ": no box, never the whole line");
        }
    }

    @Test
    @DisplayName("DET-11: a 44-character line keeps 0169's share of the line")
    void aFullLineKeepsItsShare() {
        String mrz = line(44);
        String text = passport(mrz);
        DetectedEntity dob = mrzValue(text, mrz, "DATE_OF_BIRTH");
        assertEquals(null, dob.reasonCode());
        FindingLocation.BoundingBox b = box(text, dob).orElseThrow();
        assertEquals(0.05 + 13 * 0.01 - 0.002, b.left(), 1e-9);
        assertEquals(0.05 + 19 * 0.01 + 0.002, b.left() + b.width(), 1e-9);
    }

    @Test
    @DisplayName("DET-11: a line read as several words (Tesseract) is not this rule's: the date keeps the box of its words")
    void severalWordsKeepTheRuleBefore() {
        String mrz = FIXED + " " + "<".repeat(15) + " 02";
        String text = passport(mrz);
        DetectedEntity dob = mrzValue(text, mrz, "DATE_OF_BIRTH");
        assertEquals("CHARACTERS_UNSURE", dob.reasonCode());
        FindingLocation.BoundingBox b = box(text, dob).orElseThrow();
        assertEquals(0.05 - 0.002, b.left(), 1e-9, "the date's own word, as before 0224");
        assertEquals(0.05 + 28 * 0.01 + 0.002, b.left() + b.width(), 1e-9);
    }

    @Test
    @DisplayName("DET-11: the passport number in a whole-line word is not this rule's: its box is unchanged")
    void theNumberKeepsTheRuleBefore() {
        String mrz = line(45);
        String text = passport(mrz);
        DetectedEntity number = mrzValue(text, mrz, "PASSPORT_NUMBER");
        assertEquals("CHARACTERS_UNSURE", number.reasonCode());
        FindingLocation.BoundingBox b = box(text, number).orElseThrow();
        assertEquals(0.05 - 0.002, b.left(), 1e-9);
        assertEquals(0.05 + 45 * 0.01 + 0.002, b.left() + b.width(), 1e-9, "the whole word, as before 0224");
    }
}
