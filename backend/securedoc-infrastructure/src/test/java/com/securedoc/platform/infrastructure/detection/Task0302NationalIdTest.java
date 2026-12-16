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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0302: {@code securedoc.detection.mrz-check.ocr-tolerant.enabled}. An ID card's zone as docTR reads it (the first
 * line one filler short, the filler beside the nationality read as a letter) is confirmed only with the switch on (and
 * the zone check on): then the number is covered in the zone and on the card's front. Off (the default): as 0291. The
 * card's own captions ("Ausweisnummer", "Documentnummer", "CIC") label a national ID number with or without the switch.
 * Made-up values; check digits computed by the test.
 */
class Task0302NationalIdTest {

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

    /** The zone as docTR read ts1w's cards: line 1 one filler short, line 2's filler after the nationality an "S". */
    private static String misreadZone(String number, String birth) {
        String num = pad(number, 9);
        String l1 = pad("I<XXA" + num + cd(num), 30);
        String body = birth + cd(birth) + "F" + "300101" + cd("300101") + "XXA" + pad("", 11);
        String composite = l1.substring(5, 30) + body.substring(0, 7) + body.substring(8, 15) + body.substring(18, 29);
        String l2 = body + cd(composite);
        return l1.substring(0, 29) + "\n" + l2.substring(0, 18) + "S" + l2.substring(19) + "\n" + pad("SAMPLE<<ALEX", 30);
    }

    private static final String CARD = "IDENTITY CARD\nSurname SAMPLE\nCard K0Z12345\n" + misreadZone("K0Z12345", "880229") + "\n";
    /** The zone's number, its filler and its check digit. */
    private static final String IN_ZONE = "K0Z12345<" + cd("K0Z12345<");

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

    private static List<DetectedEntity> found(boolean zoneCheck, boolean tolerant, String text, String kind) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.mrzCheck(zoneCheck);
        rules.mrzOcrTolerant(tolerant);
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).toList();
    }

    private static String at(String text, DetectedEntity e) {
        return text.substring(e.startOffset(), e.endOffset());
    }

    @Test
    @DisplayName("switch on: the misread zone is confirmed; the number covered in the zone and on the front")
    void tolerantOn() {
        List<DetectedEntity> ids = found(true, true, CARD, "NATIONAL_ID_NUMBER");
        assertEquals(2, ids.size(), ids.toString());
        for (DetectedEntity id : ids) {
            boolean zone = SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(id.detectorName());
            assertEquals(zone ? IN_ZONE : "K0Z12345", at(CARD, id), "in the zone the cover runs through the check digit");
            assertNull(id.reasonCode(), "covered");
        }
        assertTrue(ids.stream().anyMatch(e -> SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(e.detectorName())));
        assertTrue(found(true, true, CARD, "DATE_OF_BIRTH").stream()
                .anyMatch(e -> at(CARD, e).equals("880229") && e.reasonCode() == null));
    }

    @Test
    @DisplayName("switch off (the default), or the zone check off: no zone, as 0291")
    void tolerantOff() {
        assertEquals(List.of(), found(true, false, CARD, "NATIONAL_ID_NUMBER").stream()
                .filter(e -> SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(e.detectorName())).toList());
        assertEquals(List.of(), found(false, true, CARD, "NATIONAL_ID_NUMBER").stream()
                .filter(e -> SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(e.detectorName())).toList(),
                "the zone check off: the tolerant reading is never asked");
        LocalRuleBasedDetectionAdapter defaults = new LocalRuleBasedDetectionAdapter();
        defaults.mrzCheck(true);
        assertEquals(List.of(), defaults.detect(List.of(new PageInput(1, CARD, words(CARD)))).entities().stream()
                .filter(e -> SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(e.detectorName())).toList(),
                "default off");
    }

    @Test
    @DisplayName("the cards' own captions label a national ID number (with the switch off too)")
    void captions() {
        for (String caption : List.of("Ausweisnummer", "Documentnummer", "CIC")) {
            String text = "Card\n" + caption + ": LX4471932\n";
            List<DetectedEntity> ids = found(false, false, text, "NATIONAL_ID_NUMBER");
            assertEquals(1, ids.size(), caption + " " + ids);
            assertEquals("LX4471932", at(text, ids.get(0)));
            assertNull(ids.get(0).reasonCode(), caption);
        }
    }
}
