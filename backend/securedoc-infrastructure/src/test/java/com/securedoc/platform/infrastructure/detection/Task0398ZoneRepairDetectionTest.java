package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.ownlabel.MrzZone;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0398 through detection: an ID card whose zone's number check digit OCR read as the letter O (ts1w-08's shape) and
 * whose front prints the date of birth with spaces ("dd mm yyyy", ts1w-21's shape) under a caption the rules don't know.
 * With the zone repair off: no zone, nothing covered by it. On: the number in the zone and on the front, the zone's date
 * of birth, and the front's spaced date that is exactly it, all covered. A spaced date that is another date stays.
 * Made-up values; check digits computed by the test.
 */
class Task0398ZoneRepairDetectionTest {

    @AfterEach
    void off() {
        MrzZone.repair(false);
    }

    private static char cd(String s) {
        int[] w = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sum += (Character.isDigit(c) ? c - '0' : c == '<' ? 0 : c - 'A' + 10) * w[i % 3];
        }
        return (char) ('0' + sum % 10);
    }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append('<');
        return b.toString();
    }

    /** A 9-character number whose check digit is 0. */
    private static String number() {
        for (char last = '0'; last <= '9'; last++) {
            String n = "K7QZ4R21" + last;
            if (cd(n) == '0') return n;
        }
        throw new AssertionError();
    }

    /** The card: its front (number, a spaced date of birth, a spaced expiry) and its zone with the check digit read "O". */
    private static String card(String number) {
        return card(number, "510425", "25 04 1951");
    }

    private static String card(String number, String birth, String printedBirth) {
        String l1 = pad("I<XXA" + number + cd(number), 30);
        String body = birth + cd(birth) + "F" + "300513" + cd("300513") + "XXA" + pad("", 11);
        String composite = l1.substring(5, 30) + body.substring(0, 7) + body.substring(8, 15) + body.substring(18, 29);
        String l2 = body + cd(composite);
        String misread = l1.substring(0, 14) + "O" + l1.substring(15);
        return "DOCUMENTO NACIONAL\nNumero " + number + "\nFecha nac / Geb " + printedBirth + "\nValidez 13 05 2030\n"
                + misread + "\n" + l2 + "\n" + pad("SAMPLE<<ALEX", 30) + "\n";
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

    private static List<String> covered(String text, String kind) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.mrzCheck(true);
        rules.mrzOcrTolerant(true);
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals(kind) && e.reasonCode() == null)
                .map(e -> text.substring(e.startOffset(), e.endOffset())).toList();
    }

    @Test
    void offTheZoneIsNotConfirmedAndTheSpacedDateIsNotCovered() {
        String text = card(number());
        assertTrue(covered(text, "DATE_OF_BIRTH").stream().noneMatch(v -> v.equals("25 04 1951") || v.equals("510425")),
                covered(text, "DATE_OF_BIRTH").toString());
    }

    @Test
    void onTheZoneIsConfirmedAndItsNumberAndBirthDateAreCoveredWhereverPrinted() {
        String number = number();
        String text = card(number);
        MrzZone.repair(true);
        List<String> ids = covered(text, "NATIONAL_ID_NUMBER");
        List<String> births = covered(text, "DATE_OF_BIRTH");
        // In the zone the cover runs through the check digit, as read ("O", the repair reads it as 0); the copy is the number.
        assertTrue(ids.contains(number + "O") && ids.contains(number), ids.toString());
        assertTrue(births.contains("510425"), births.toString());
        assertTrue(births.contains("25 04 1951"), births.toString());
        assertTrue(births.stream().noneMatch(v -> v.contains("2030") || v.equals("300513")), "the expiry stays: " + births);
    }

    @Test
    void onADayFirstPrintedDateWithTheDayTwelveOrLessIsTheZonesDateOfBirthToo() {
        String number = number();
        String text = card(number, "610710", "10/07/1961"); // 10 July 1961, read month first it would be 7 October
        assertTrue(covered(text, "DATE_OF_BIRTH").stream().noneMatch("10/07/1961"::equals), "off: not linked");
        MrzZone.repair(true);
        List<String> births = covered(text, "DATE_OF_BIRTH");
        assertTrue(births.contains("610710"), births.toString());
        assertTrue(births.contains("10/07/1961"), births.toString());
    }
}
