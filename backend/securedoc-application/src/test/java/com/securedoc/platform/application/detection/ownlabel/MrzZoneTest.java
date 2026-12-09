package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0291 (R1/R3): a machine-readable zone (ICAO 9303 TD1, TD2, TD3) is confirmed only when every check digit passes.
 * The zones are made up here: their check digits are computed by {@link #cd}, an independent copy of the ICAO rule,
 * which ICAO's own published specimen line (a fictional "Utopia" passport) checks first.
 */
class MrzZoneTest {

    /** ICAO 9303 part 3, 4.9, written again here so the test does not trust the code under test. */
    static char cd(String characters) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < characters.length(); i++) {
            char c = characters.charAt(i);
            int v = Character.isDigit(c) ? c - '0' : c == '<' ? 0 : c - 'A' + 10;
            sum += v * weights[i % 3];
        }
        return (char) ('0' + sum % 10);
    }

    static String pad(String s, int length) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < length) b.append('<');
        return b.toString();
    }

    /** A made-up TD3 passport zone: 2 lines of 44. */
    static String td3(String code, String number, String birth, String expiry, String personal) {
        String l1 = pad(code + "XXASAMPLE<<ALEX", 44);
        String num = pad(number, 9);
        String pers = pad(personal, 14);
        String persCheck = personal.isEmpty() ? "<" : String.valueOf(cd(pers));
        String body = num + cd(num) + "XXA" + birth + cd(birth) + "F" + expiry + cd(expiry) + pers + persCheck;
        String composite = body.substring(0, 10) + body.substring(13, 20) + body.substring(21, 43);
        return l1 + "\n" + body + cd(composite);
    }

    /** A made-up TD2 zone: 2 lines of 36. */
    static String td2(String code, String number, String birth, String expiry, String optional) {
        String l1 = pad(code + "XXASAMPLE<<ALEX", 36);
        String num = pad(number, 9);
        String body = num + cd(num) + "XXA" + birth + cd(birth) + "M" + expiry + cd(expiry) + pad(optional, 7);
        String composite = body.substring(0, 10) + body.substring(13, 20) + body.substring(21, 35);
        return l1 + "\n" + body + cd(composite);
    }

    /** A made-up TD1 ID card zone: 3 lines of 30 (a number of up to 9 characters). */
    static String td1(String code, String number, String optional1, String birth, String expiry, String optional2) {
        String num = pad(number, 9);
        String l1 = pad(code + "XXA" + num + cd(num) + optional1, 30);
        String l2body = birth + cd(birth) + "F" + expiry + cd(expiry) + "XXA" + pad(optional2, 11);
        String composite = l1.substring(5, 30) + l2body.substring(0, 7) + l2body.substring(8, 15) + l2body.substring(18, 29);
        return l1 + "\n" + l2body + cd(composite) + "\n" + pad("SAMPLE<<ALEX", 30);
    }

    private static String at(String text, MrzZone.Field field) {
        return text.substring(field.start(), field.end());
    }

    @Test
    @DisplayName("the check digit: ICAO's published specimen line (fictional) passes every digit")
    void icaoSpecimen() {
        String line = "L898902C36UTO7408122F1204159ZE184226B<<<<<10";
        assertEquals(6, MrzZone.checkDigit(line.substring(0, 9)));
        assertEquals(2, MrzZone.checkDigit(line.substring(13, 19)));
        assertEquals(9, MrzZone.checkDigit(line.substring(21, 27)));
        assertEquals(1, MrzZone.checkDigit(line.substring(28, 42)));
        assertEquals(0, MrzZone.checkDigit(line.substring(0, 10) + line.substring(13, 20) + line.substring(21, 43)));
        assertEquals(cd("L898902C3") - '0', MrzZone.checkDigit("L898902C3"));
        assertEquals(-1, MrzZone.checkDigit("ab1"), "a character outside A-Z, 0-9 and the filler");
    }

    @Test
    @DisplayName("TD3 passport: confirmed; the number is a passport number, the date a date of birth, at their places")
    void td3Passport() {
        String text = "PASSPORT\nName SAMPLE\n" + td3("P<", "ZX1234567", "850315", "310101", "") + "\n";
        List<MrzZone.Zone> zones = MrzZone.find(text);
        assertEquals(1, zones.size());
        MrzZone.Zone zone = zones.get(0);
        assertEquals(MrzZone.Format.TD3, zone.format());
        assertEquals(EntityType.PASSPORT_NUMBER, zone.number().kind());
        assertEquals("ZX1234567", at(text, zone.number()));
        assertEquals("850315", at(text, zone.birth()));
        assertEquals(List.of(), zone.personal(), "no personal number");
    }

    @Test
    @DisplayName("TD3 with a personal number: the personal number is a national ID number")
    void td3PersonalNumber() {
        String text = td3("P<", "ZX1234567", "850315", "310101", "AB12345678");
        MrzZone.Zone zone = MrzZone.find(text).get(0);
        assertEquals(1, zone.personal().size());
        assertEquals(EntityType.NATIONAL_ID_NUMBER, zone.personal().get(0).kind());
        assertEquals("AB12345678", at(text, zone.personal().get(0)));
    }

    @Test
    @DisplayName("TD2: code I is an ID card, its number a national ID number; optional data with digits too")
    void td2IdCard() {
        String text = td2("I<", "Q8765432", "920101", "300606", "77<12");
        MrzZone.Zone zone = MrzZone.find(text).get(0);
        assertEquals(MrzZone.Format.TD2, zone.format());
        assertEquals(EntityType.NATIONAL_ID_NUMBER, zone.number().kind());
        assertEquals("Q8765432", at(text, zone.number()), "trailing filler taken off");
        assertEquals("920101", at(text, zone.birth()));
        assertEquals("7712", zone.personal().get(0).value());
    }

    @Test
    @DisplayName("TD1 ID card (I, A, C): confirmed; number, date of birth and optional national number")
    void td1IdCard() {
        for (String code : List.of("I<", "ID", "A<", "C<")) {
            String text = "IDENTITY CARD\n" + td1(code, "K0Z12345", "", "880229", "290101", "4401235550") + "\n";
            List<MrzZone.Zone> zones = MrzZone.find(text);
            assertEquals(1, zones.size(), code);
            MrzZone.Zone zone = zones.get(0);
            assertEquals(MrzZone.Format.TD1, zone.format());
            assertEquals(EntityType.NATIONAL_ID_NUMBER, zone.number().kind(), code);
            assertEquals("K0Z12345", at(text, zone.number()));
            assertEquals("880229", at(text, zone.birth()));
            assertEquals("4401235550", at(text, zone.personal().get(0)));
        }
    }

    @Test
    @DisplayName("TD1 with a number longer than 9 characters: it goes on into the optional data, with its own check digit")
    void td1LongNumber() {
        String number = "AB123456789";
        String whole = number;
        String l1 = pad("I<XXA" + number.substring(0, 9) + "<" + number.substring(9) + cd(whole), 30);
        String l2body = "880229" + cd("880229") + "F" + "290101" + cd("290101") + "XXA" + pad("", 11);
        String composite = l1.substring(5, 30) + l2body.substring(0, 7) + l2body.substring(8, 15) + l2body.substring(18, 29);
        String text = l1 + "\n" + l2body + cd(composite) + "\n" + pad("SAMPLE<<ALEX", 30);
        MrzZone.Zone zone = MrzZone.find(text).get(0);
        assertEquals(number, zone.number().value());
        assertTrue(at(text, zone.number()).startsWith("AB1234567") && at(text, zone.number()).endsWith("89"));
        assertEquals(List.of(), zone.personal());
    }

    @Test
    @DisplayName("one character misread anywhere the digits cover: not confirmed (today's reading decides)")
    void oneCharacterOff() {
        String good = td1("I<", "K0Z12345", "", "880229", "290101", "4401235550");
        assertEquals(1, MrzZone.find(good).size());
        String[] lines = good.split("\n");
        // the number, the date of birth, the expiry, the optional data: each changed once.
        int[][] places = {{0, 7}, {1, 2}, {1, 10}, {1, 20}, {0, 16}};
        for (int[] place : places) {
            char[] line = lines[place[0]].toCharArray();
            char was = line[place[1]];
            line[place[1]] = was == '7' ? '1' : was == '<' ? '7' : '7';
            if (line[place[1]] == was) line[place[1]] = '8';
            String[] changed = lines.clone();
            changed[place[0]] = new String(line);
            assertEquals(0, MrzZone.find(String.join("\n", changed)).size(),
                    "changed line " + place[0] + " character " + place[1]);
        }
        String td3 = td3("P<", "ZX1234567", "850315", "310101", "AB12345678");
        String spoiled = td3.substring(0, td3.length() - 1) + (td3.endsWith("0") ? "1" : "0");
        assertEquals(0, MrzZone.find(spoiled).size(), "the composite digit");
    }

    @Test
    @DisplayName("a line read one character short or long, or with a mark OCR added: no zone")
    void wrongLength() {
        String good = td3("P<", "ZX1234567", "850315", "310101", "");
        String[] lines = good.split("\n");
        assertEquals(0, MrzZone.find(lines[0] + "\n" + lines[1].substring(1)).size(), "43 characters");
        assertEquals(0, MrzZone.find(lines[0] + "\n" + lines[1] + "<").size(), "45 characters");
        assertEquals(0, MrzZone.find(lines[0] + "\n" + lines[1].replace('<', 'c')).size(), "a filler read as c");
    }

    @Test
    @DisplayName("spaces OCR put in, and the filler read as «: still the zone, the places in the page text")
    void spacesAndGuillemets() {
        String good = td1("I<", "K0Z12345", "", "880229", "290101", "4401235550");
        String spaced = good.replace("K0Z1", "K0Z 1").replace("<<<", "«<<");
        MrzZone.Zone zone = MrzZone.find(spaced).get(0);
        assertEquals("K0Z 12345", at(spaced, zone.number()));
        assertEquals("K0Z12345", zone.number().value());
    }

    @Test
    @DisplayName("a visa (code V) or any code other than P, I, A, C: no zone here")
    void otherCodes() {
        assertEquals(0, MrzZone.find(td3("V<", "ZX1234567", "850315", "310101", "")).size());
        assertEquals(0, MrzZone.find(td2("X<", "Q8765432", "920101", "300606", "")).size());
    }

    @Test
    @DisplayName("two zones on one page (a passport and an ID card), each found once")
    void twoZones() {
        String text = td3("P<", "ZX1234567", "850315", "310101", "") + "\nsome text\n"
                + td1("I<", "K0Z12345", "", "880229", "290101", "");
        List<MrzZone.Zone> zones = MrzZone.find(text);
        assertEquals(2, zones.size());
        assertEquals(EntityType.PASSPORT_NUMBER, zones.get(0).number().kind());
        assertEquals(EntityType.NATIONAL_ID_NUMBER, zones.get(1).number().kind());
    }
}
