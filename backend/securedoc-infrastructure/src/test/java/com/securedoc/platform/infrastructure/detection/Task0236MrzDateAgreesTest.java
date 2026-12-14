package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0236 (overnight Review aim; v6d-08, v6d-14, v6d-24 passports): OCR read the caption "Date of birth" with a stray
 * letter ("Date ofl birth"), so the printed date had no own label and was dropped ("Sex" below counted as another label);
 * the final check, reading the delivered file exactly, found it and held it LEFT_READABLE. On v6d-24 the MRZ line was
 * also read as 43 characters, so its date of birth went to a person. When the MRZ's date of birth passes its check digit,
 * a printed date on the page that is exactly that date is that date of birth: covered, and it settles the MRZ date as
 * 0179's printed date does. Synthetic values (ICAO-style specimen); each word 0.01 of the page wide per character.
 */
class Task0236MrzDateAgreesTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** Date of birth 690702 (check digit 0), passport number check digit 3, expiry 310101 (check digit 2). */
    private static final String MRZ_44 = "A725561213USA6907020F3101012<<<<<<<<<<<<<<00";
    private static final String MRZ_43 = "A725561213USA6907020F3101012<<<<<<<<<<<<<<0";
    /** The date of birth's check digit misread (0 → 8). */
    private static final String MRZ_BAD_CHECK = "A725561213USA6907028F3101012<<<<<<<<<<<<<<00";

    private static String passport(String caption, String printedDob, String mrzLine) {
        return "PASSPORT UNITED STATES OF AMERICA\nPassport No.\nA72556121\nSurname\nSAMPLE\n" + caption + "\n"
                + printedDob + "\nSex\nF\nDate of expiration\n01 JAN 2031\n"
                + "P<USASAMPLE<<DANA<<<<<<<<<<<<<<<<<<<<<<<<<<<<\n" + mrzLine + "\n";
    }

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

    private List<DetectedEntity> dates(String text) {
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals("DATE_OF_BIRTH")).toList();
    }

    private static List<DetectedEntity> at(List<DetectedEntity> found, String text, String value) {
        int from = text.indexOf(value);
        return found.stream().filter(e -> e.startOffset() < from + value.length() && e.endOffset() > from).toList();
    }

    @Test
    @DisplayName("DET-10: v6d-08: a misread caption, the MRZ's date agrees: the printed date is covered")
    void theMrzDateCoversThePrintedDateUnderAMisreadCaption() {
        String text = passport("Date ofl birth", "02 JUL 1969", MRZ_44);
        List<DetectedEntity> found = dates(text);
        List<DetectedEntity> printed = at(found, text, "02 JUL 1969");
        assertEquals(1, printed.size(), "the printed date is found once");
        assertEquals(null, printed.get(0).reasonCode(), "covered, no person");
        // Task 0244 part 2 (design chat 6 Dec 02:36): the caption one letter off ("Date ofl birth") with a valid date is
        // the date of birth's own label now, before the MRZ agreement is asked (was "MRZ").
        assertEquals("Date ofl birth", printed.get(0).labelWords());
        assertEquals(null, at(found, text, MRZ_44).get(0).reasonCode(), "the MRZ date is covered as before");
        assertTrue(at(found, text, "01 JAN 2031").isEmpty(), "the expiry date stays readable");
    }

    @Test
    @DisplayName("DET-10: v6d-24: a misread caption and a 43-character MRZ line: both places agree, both covered")
    void bothPlacesAgreeOnAShortMrzLine() {
        String text = passport("Date ofl birth", "02 JUL 1969", MRZ_43);
        List<DetectedEntity> found = dates(text);
        assertEquals(null, at(found, text, "02 JUL 1969").get(0).reasonCode());
        DetectedEntity mrz = at(found, text, MRZ_43).get(0);
        assertEquals(null, mrz.reasonCode(), "settled by the printed date");
        assertEquals(SensitiveDataDetectionPort.MRZ_WORD_DETECTOR, mrz.detectorName());
    }

    @Test
    @DisplayName("DET-10: an exactly read caption: one finding at the printed place, as before")
    void anExactCaptionGivesOneFinding() {
        String text = passport("Date of birth", "02 JUL 1969", MRZ_44);
        List<DetectedEntity> printed = at(dates(text), text, "02 JUL 1969");
        assertEquals(1, printed.size());
        assertEquals("Date of birth", printed.get(0).labelWords());
    }

    @Test
    @DisplayName("DET-10: a printed date a day off, or an MRZ date whose check digit fails: as before")
    void noAgreementNoChange() {
        String dayOff = passport("Date ofl birth", "03 JUL 1969", MRZ_43);
        List<DetectedEntity> found = dates(dayOff);
        // Task 0244 part 2: the printed date is covered under its caption one letter off (was dropped: no own label).
        assertEquals(1, at(found, dayOff, "03 JUL 1969").size(), "covered under the caption one letter off");
        assertEquals(null, at(found, dayOff, "03 JUL 1969").get(0).reasonCode());
        assertEquals("CHARACTERS_UNSURE", at(found, dayOff, MRZ_43).get(0).reasonCode());

        String badCheck = passport("Date ofl birth", "02 JUL 1969", MRZ_BAD_CHECK);
        // Task 0244 part 2: no checked MRZ date, no agreement; the caption one letter off covers it (was: nothing).
        assertEquals(1, at(dates(badCheck), badCheck, "02 JUL 1969").size(), "covered under the caption one letter off");
    }
}
