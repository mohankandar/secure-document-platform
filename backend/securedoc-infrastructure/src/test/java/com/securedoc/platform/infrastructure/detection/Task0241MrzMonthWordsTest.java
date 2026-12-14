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
 * Task 0241 (v6-14 passport, Review): the MRZ line was read as 43 characters, so its date of birth goes to a person
 * unless the printed date of birth agrees (0179, 0236). The printed date was "DD OCT YYYY": reading look-alikes as
 * digits turned the month word "OCT" into "0CT", no date, so the two never agreed and the page went to Review.
 * Look-alikes are read as digits only in a part of the date that holds a real digit. Synthetic values (ICAO-style
 * specimen); each word 0.01 of the page wide per character.
 */
class Task0241MrzMonthWordsTest {

    private final LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();

    /** Date of birth 691002 (check digit 2), passport number check digit 3; read as 43 characters. */
    private static final String MRZ_43_OCT = "A725561213USA6910022F3101012<<<<<<<<<<<<<<0";
    /** Date of birth 690711 (check digit 2); read as 43 characters. */
    private static final String MRZ_43_JUL = "A725561213USA6907112F3101012<<<<<<<<<<<<<<0";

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
    @DisplayName("DET-10: v6-14: a printed 'DD OCT YYYY' date of birth settles a 43-character MRZ line")
    void anOctoberDateAgreesWithAShortMrzLine() {
        String text = passport("Date of birth", "02 OCT 1969", MRZ_43_OCT);
        List<DetectedEntity> found = dates(text);
        assertEquals(null, at(found, text, "02 OCT 1969").get(0).reasonCode(), "the printed date: covered");
        DetectedEntity mrz = at(found, text, MRZ_43_OCT).get(0);
        assertEquals(null, mrz.reasonCode(), "settled by the printed date");
        assertEquals(SensitiveDataDetectionPort.MRZ_WORD_DETECTOR, mrz.detectorName());
    }

    @Test
    @DisplayName("DET-10: a month word with a lower-case l ('Jul') agrees too; look-alikes in a numeric date still read")
    void otherMonthWordsAndMisreadDigits() {
        String jul = passport("Date of birth", "11 Jul 1969", MRZ_43_JUL);
        assertEquals(null, at(dates(jul), jul, MRZ_43_JUL).get(0).reasonCode());
        String numeric = passport("Date of birth", "1O/O2/l969", MRZ_43_OCT);
        assertEquals(null, at(dates(numeric), numeric, MRZ_43_OCT).get(0).reasonCode(), "1O/O2/l969 is 2 Oct 1969");
    }

    @Test
    @DisplayName("DET-10: an October date a day off, or another month: the short MRZ line still goes to a person")
    void noAgreementStillAPerson() {
        String dayOff = passport("Date of birth", "03 OCT 1969", MRZ_43_OCT);
        assertEquals("CHARACTERS_UNSURE", at(dates(dayOff), dayOff, MRZ_43_OCT).get(0).reasonCode());
        String otherMonth = passport("Date of birth", "02 NOV 1969", MRZ_43_OCT);
        assertEquals("CHARACTERS_UNSURE", at(dates(otherMonth), otherMonth, MRZ_43_OCT).get(0).reasonCode());
        assertTrue(at(dates(dayOff), dayOff, "01 JAN 2031").isEmpty(), "the expiry date stays readable");
    }
}
