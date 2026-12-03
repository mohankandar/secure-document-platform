package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.service.FindingLocationMapper;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0179 (owner option A; design chat question M1, v6d-08 and v6d-14): a passport's MRZ line not read as 44
 * characters sent its date of birth to a person. When the printed date of birth, covered under its own label, is the
 * same date, two printed places agree: the MRZ date is covered, with its share of the one OCR word that holds it, so the
 * passport number in the same word stays visible. A different date, no printed date, or a date over several OCR words:
 * a person, as before. Synthetic values; each word gets a place 0.01 of the page wide per character.
 */
class Task0179MrzAgreementTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    private static final String MRZ_46 = "A725561213USA6907020F3101012<<<<<cc<cc<c<c<<02";

    private static String passport(String printedDob, String mrzLine) {
        return "PASSPORT\nUnited States of America\nSurname: SAMPLE Given names: DANA\nPassport No. A72556121\n"
                + (printedDob == null ? "" : "Date of birth " + printedDob + "\n")
                + "P<USASAMPLE<<DANA<<<<<<<<<<<<<<<<<<<<<<<<<<<<\n" + mrzLine + "\n";
    }

    /** One span per word: left 0.05 + 0.01 a character of the line, a row 0.03 high per line. */
    private static List<TextSpan> words(String text) {
        List<TextSpan> spans = new ArrayList<>();
        int lineStart = 0;
        int row = 0;
        for (String line : text.split("\n", -1)) {
            int i = 0;
            while (i < line.length()) {
                if (line.charAt(i) == ' ') { i++; continue; }
                int j = i;
                while (j < line.length() && line.charAt(j) != ' ') j++;
                spans.add(new TextSpan(lineStart + i, lineStart + j, 0.05 + i * 0.01, 0.05 + row * 0.03,
                        (j - i) * 0.01, 0.02, 0.9));
                i = j;
            }
            lineStart += line.length() + 1;
            row++;
        }
        return spans;
    }

    private List<DetectedEntity> found(String text, String kind) {
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).toList();
    }

    private static DetectedEntity mrz(List<DetectedEntity> found, String text, String line) {
        int lineAt = text.indexOf(line);
        return found.stream().filter(e -> e.startOffset() >= lineAt).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("DET-10: the printed date of birth agrees with a 46-character MRZ line: the MRZ date is covered on its own characters")
    void thePrintedDateOfBirthSettlesTheMrzDate() {
        String text = passport("07/02/1969", MRZ_46);
        DetectedEntity dob = mrz(found(text, "DATE_OF_BIRTH"), text, MRZ_46);
        assertEquals("690702", text.substring(dob.startOffset(), dob.endOffset()));
        assertEquals(null, dob.reasonCode(), "covered");
        assertEquals(SensitiveDataDetectionPort.MRZ_WORD_DETECTOR, dob.detectorName());
        DetectedEntity number = mrz(found(text, "PASSPORT_NUMBER"), text, MRZ_46);
        assertEquals("CHARACTERS_UNSURE", number.reasonCode(), "the passport number is not settled by the date");

        var box = FindingLocationMapper.resolveBoundingBox(new PageText(1, 1000, 1000, text, words(text)),
                dob.startOffset(), dob.endOffset(), dob.detectorName()).orElseThrow();
        // OCR read 46 characters over the 44 printed ones (the extra two are in the filler): the word's 0.46 holds 44.
        // The date is printed characters 13-18; word and line agree, so the box is those, with the usual 0.002 pad.
        double pitch = 0.46 / 44;
        assertEquals(0.05 + 13 * pitch - 0.002, box.left(), 1e-9);
        assertEquals(6 * pitch + 0.004, box.width(), 1e-9);
        assertTrue(box.left() > 0.05 + 9 * pitch + pitch, "the passport number and its check digit stay visible");
    }

    @Test
    @DisplayName("DET-10: a printed date of birth that differs, or none, leaves the MRZ date with a person")
    void aDifferentOrMissingPrintedDateStaysWithAPerson() {
        String other = passport("07/03/1969", MRZ_46);
        assertEquals("CHARACTERS_UNSURE", mrz(found(other, "DATE_OF_BIRTH"), other, MRZ_46).reasonCode());
        String none = passport(null, MRZ_46);
        assertEquals("CHARACTERS_UNSURE", mrz(found(none, "DATE_OF_BIRTH"), none, MRZ_46).reasonCode());
    }

    @Test
    @DisplayName("DET-10: an MRZ date over several OCR words, or a page without word places, stays with a person")
    void aDateOverSeveralWordsStaysWithAPerson() {
        String split = "A725561213USA6 907 020F3101012<<<<<cc<cc<c<c<<02";
        String text = passport("07/02/1969", split);
        assertEquals("CHARACTERS_UNSURE", mrz(found(text, "DATE_OF_BIRTH"), text, split).reasonCode());
        // OCR split the line inside its rest: the first word's printed characters are not known.
        String tail = "A725561213USA6907020F3101012<<<<< cc<cc<c<c<<02";
        String inTail = passport("07/02/1969", tail);
        assertEquals("CHARACTERS_UNSURE", mrz(found(inTail, "DATE_OF_BIRTH"), inTail, tail).reasonCode());
        // The date's characters twice in the word (here the expiry reads the same): not found exactly once.
        String twice = "A725561213USA6907020F6907020<<<<<cc<cc<c<c<<02";
        String twiceText = passport("07/02/1969", twice);
        assertEquals("CHARACTERS_UNSURE", mrz(found(twiceText, "DATE_OF_BIRTH"), twiceText, twice).reasonCode());
        String plain = passport("07/02/1969", MRZ_46);
        DetectedEntity noPlaces = rules.detect(List.of(new PageInput(1, plain))).entities().stream()
                .filter(e -> e.entityType().equals("DATE_OF_BIRTH") && e.startOffset() >= plain.indexOf(MRZ_46))
                .findFirst().orElseThrow();
        assertEquals("CHARACTERS_UNSURE", noPlaces.reasonCode());
    }

    @Test
    @DisplayName("DET-10: v6d-08's MRZ line, split by OCR where its boxes don't match its characters: the box still covers the date, not the number")
    void aSplitLineWhoseWordBoxesDontMatchItsCharacters() {
        // Tesseract on v6d-08's passport (synthetic values): line 2 as two words, places as the 0181 replay recorded them.
        // "32361087" is boxed about two characters wider than it reads, so the next word's box starts two late.
        String text = "32361087 79USA5107085F3105216<<<<<<ccccccccccQ";
        var page = new PageText(1, 1000, 1000, text, List.of(
                new TextSpan(0, 8, 0.11818181818181818, 0.4727272727272727, 0.13903743315508021, 0.011983471074380166, 0.38),
                new TextSpan(9, 46, 0.260427807486631, 0.4727272727272727, 0.47754010695187166, 0.011983471074380166, 0.17)));
        int dob = text.indexOf("510708");
        var box = FindingLocationMapper.resolveMrzWordBox(page, dob, dob + 6).orElseThrow();
        double lineLeft = 0.11818181818181818;
        double pitch = (0.260427807486631 + 0.47754010695187166 - lineLeft) / 44;
        // The printed date is characters 13-18 of the line; the word's share alone began at 0.3135, inside the first digit.
        assertTrue(box.left() <= lineLeft + 13 * pitch, "the date's first digit is covered");
        assertTrue(box.left() + box.width() >= lineLeft + 19 * pitch, "the date's last digit is covered");
        assertTrue(box.left() >= lineLeft + 10 * pitch, "the passport number and its check digit stay visible");
    }

    @Test
    @DisplayName("DET-10: when the word's share and the line's share disagree by more than a character, a person")
    void sharesThatDisagreeLeaveTheValueWithAPerson() {
        // A line whose places don't spread over 44 characters: the date's word share and line share are far apart.
        String text = "690702";
        var page = new PageText(1, 1000, 1000, text, List.of(new TextSpan(0, 6, 0.30, 0.50, 0.06, 0.02, 0.9)));
        assertTrue(FindingLocationMapper.resolveMrzWordBox(page, 0, 6).isEmpty());
    }
}
