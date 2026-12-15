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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0291 (R1/R3; owner 8 Dec 21:03): {@code securedoc.detection.mrz-check.enabled}. On: a machine-readable zone whose
 * check digits all pass proves its number (a passport's, or an ID card's national ID number), its date of birth and its
 * optional national number, each covered with its share of its line; the same number printed on the card's front is
 * covered whatever its caption. Off (the default): as before 0291. Made-up zones (check digits computed by the test).
 */
class Task0291MrzCheckTest {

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

    /** A made-up ID card's TD1 zone (3 x 30). */
    private static String td1(String number, String birth, String optional2) {
        String num = pad(number, 9);
        String l1 = pad("I<XXA" + num + cd(num), 30);
        String body = birth + cd(birth) + "F" + "300101" + cd("300101") + "XXA" + pad(optional2, 11);
        String composite = l1.substring(5, 30) + body.substring(0, 7) + body.substring(8, 15) + body.substring(18, 29);
        return l1 + "\n" + body + cd(composite) + "\n" + pad("SAMPLE<<ALEX", 30);
    }

    /** A made-up passport's TD3 zone (2 x 44). */
    private static String td3(String number, String birth) {
        String num = pad(number, 9);
        String body = num + cd(num) + "XXA" + birth + cd(birth) + "M" + "310101" + cd("310101") + pad("", 14) + "<";
        String composite = body.substring(0, 10) + body.substring(13, 20) + body.substring(21, 43);
        return pad("P<XXASAMPLE<<ALEX", 44) + "\n" + body + cd(composite);
    }

    private static final String CARD = "IDENTITY CARD\nSurname SAMPLE\nCard K0Z12345\nBorn 29.02.1988\n"
            + td1("K0Z12345", "880229", "") + "\n";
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

    private static List<DetectedEntity> found(boolean on, String text, String kind) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.mrzCheck(on);
        return rules.detect(List.of(new PageInput(1, text, words(text)))).entities().stream()
                .filter(e -> e.entityType().equals(kind)).toList();
    }

    private static String at(String text, DetectedEntity e) {
        return text.substring(e.startOffset(), e.endOffset());
    }

    @Test
    @DisplayName("switch on: an ID card's confirmed zone gives a covered national ID number, on the zone and on the front")
    void idCardOn() {
        List<DetectedEntity> ids = found(true, CARD, "NATIONAL_ID_NUMBER");
        assertEquals(2, ids.size(), "the zone's number and its printed copy: " + ids);
        for (DetectedEntity id : ids) {
            boolean zone = SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(id.detectorName());
            assertEquals(zone ? IN_ZONE : "K0Z12345", at(CARD, id), "in the zone the cover runs through the check digit");
            assertNull(id.reasonCode(), "covered");
        }
        DetectedEntity inZone = ids.stream().filter(e -> e.startOffset() > CARD.indexOf("I<XXA")).findFirst().orElseThrow();
        assertEquals(SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR, inZone.detectorName());
        List<DetectedEntity> dobs = found(true, CARD, "DATE_OF_BIRTH");
        assertTrue(dobs.stream().anyMatch(e -> at(CARD, e).equals("880229") && e.reasonCode() == null),
                "the zone's date of birth, covered: " + dobs);
        assertTrue(dobs.stream().anyMatch(e -> at(CARD, e).equals("29.02.1988") && e.reasonCode() == null),
                "the printed date that is the zone's date of birth, covered: " + dobs);
    }

    @Test
    @DisplayName("switch off (the default): the ID card's zone gives no national ID number (as before 0291)")
    void idCardOff() {
        assertEquals(List.of(), found(false, CARD, "NATIONAL_ID_NUMBER"));
        LocalRuleBasedDetectionAdapter defaults = new LocalRuleBasedDetectionAdapter();
        assertEquals(List.of(), defaults.detect(List.of(new PageInput(1, CARD, words(CARD)))).entities().stream()
                .filter(e -> e.entityType().equals("NATIONAL_ID_NUMBER")).toList(), "default off");
    }

    @Test
    @DisplayName("the zone's optional national number (digits) is a national ID number, covered")
    void optionalNumber() {
        String text = "IDENTITY CARD\n" + td1("K0Z12345", "880229", "4401235550") + "\n";
        assertTrue(found(true, text, "NATIONAL_ID_NUMBER").stream()
                .anyMatch(e -> at(text, e).equals("4401235550") && e.reasonCode() == null));
    }

    @Test
    @DisplayName("box: a zone value is its share of its 30-character line, not the whole line's word")
    void boxIsTheShare() {
        DetectedEntity id = found(true, CARD, "NATIONAL_ID_NUMBER").stream()
                .filter(e -> SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(e.detectorName())).findFirst().orElseThrow();
        PageText page = new PageText(1, 1000, 1000, CARD, words(CARD));
        var box = FindingLocationMapper.resolveBoundingBox(page, id.startOffset(), id.endOffset(), id.detectorName())
                .orElseThrow();
        // The line is one word 0.30 wide from 0.05: the number, its filler and its check digit, characters 6-15
        // (counted from 1), are 0.05 + 5..15 x 0.01.
        assertEquals(0.05 + 5 * 0.01 - 0.002, box.left(), 1e-9);
        assertEquals(10 * 0.01 + 0.004, box.width(), 1e-9);
    }

    @Test
    @DisplayName("switch on, a passport's confirmed TD3 zone: its number covered (no CHARACTERS_UNSURE), as one finding")
    void passportOn() {
        String text = "PASSPORT\n" + td3("ZX1234567", "850315") + "\n";
        List<DetectedEntity> numbers = found(true, text, "PASSPORT_NUMBER");
        assertEquals(1, numbers.size(), numbers.toString());
        assertEquals("ZX1234567" + cd("ZX1234567"), at(text, numbers.get(0)), "the number and its check digit");
        assertNull(numbers.get(0).reasonCode());
        assertEquals(SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR, numbers.get(0).detectorName());
        // Off: today's line reading still covers a well-read line 2 (task 0169).
        List<DetectedEntity> before = found(false, text, "PASSPORT_NUMBER");
        assertEquals(1, before.size());
        assertEquals(SensitiveDataDetectionPort.MRZ_DETECTOR, before.get(0).detectorName());
    }

    @Test
    @DisplayName("a zone with a misread character: not confirmed; nothing from 0291, today's reading only")
    void misreadZone() {
        String text = CARD.replace("880229", "880228");
        assertEquals(List.of(), found(true, text, "NATIONAL_ID_NUMBER").stream()
                .filter(e -> SensitiveDataDetectionPort.MRZ_ZONE_DETECTOR.equals(e.detectorName())).toList());
    }

    @Test
    @DisplayName("the national ID label rule: 'National ID' covers its value; 'ID number' alone and 'State ID' do not")
    void labelRule() {
        String own = "Buyer\nNational ID: X4471932K\n";
        List<DetectedEntity> covered = found(false, own, "NATIONAL_ID_NUMBER");
        assertEquals(1, covered.size(), covered.toString());
        assertEquals("X4471932K", at(own, covered.get(0)));
        assertNull(covered.get(0).reasonCode());
        assertEquals(List.of(), found(false, "Member ID number: 55123908\n", "NATIONAL_ID_NUMBER"));
        assertEquals(List.of(), found(false, "State ID: 55123908\n", "NATIONAL_ID_NUMBER"));
        assertEquals(List.of(), found(false, "National ID: 12/03/1990\n", "NATIONAL_ID_NUMBER"), "a date is no number");
    }
}
