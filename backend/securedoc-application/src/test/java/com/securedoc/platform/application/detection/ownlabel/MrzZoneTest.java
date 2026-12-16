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
        assertEquals("ZX1234567" + cd("ZX1234567"), at(text, zone.number()));
        assertEquals("850315", at(text, zone.birth()));
        assertEquals(List.of(), zone.personal(), "no personal number");
    }

    @Test
    @DisplayName("the number's place runs on through its check digit, fillers between included; its value is the number")
    void theNumbersPlaceRunsThroughItsCheckDigit() {
        String td3 = td3("P<", "ZX1234567", "850315", "310101", "");
        MrzZone.Zone passport = MrzZone.find(td3).get(0);
        assertEquals("ZX1234567" + cd("ZX1234567"), at(td3, passport.number()));
        assertEquals("ZX1234567", passport.number().value());

        String td2 = td2("I<", "Q8765432", "920101", "300606", "77<12");
        assertEquals("Q8765432<" + cd("Q8765432<"), at(td2, MrzZone.find(td2).get(0).number()));

        String td1 = td1("I<", "K0Z12345", "", "880229", "290101", "4401235550");
        assertEquals("K0Z12345<" + cd("K0Z12345<"), at(td1, MrzZone.find(td1).get(0).number()));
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
        assertEquals("Q8765432<" + cd("Q8765432<"), at(text, zone.number()), "the filler and the check digit with it");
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
            assertEquals("K0Z12345<" + cd("K0Z12345<"), at(text, zone.number()));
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
        assertTrue(at(text, zone.number()).startsWith("AB1234567") && at(text, zone.number()).endsWith("89" + cd(whole)));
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
        assertEquals("K0Z 12345<" + cd("K0Z12345<"), at(spaced, zone.number()));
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

    // ------------------------------------------------------------------------------- task 0302: OCR's filler misreadings

    /** A made-up TD1 zone as the generator of the test set prints it: the nationality and fillers after it. */
    private static String[] card() {
        return td1("I<", "K0Z12345", "", "880229", "290101", "").split("\n");
    }

    @Test
    @DisplayName("0302: a TD1 first line read one filler short (as docTR reads it): confirmed only with the switch on")
    void td1OneFillerShort() {
        String[] l = card();
        String text = "CARD\n" + l[0].substring(0, 29) + "\n" + l[1] + "\n" + l[2] + "\n";
        assertEquals(0, MrzZone.find(text).size(), "switch off: as 0291");
        assertEquals(0, MrzZone.find(text, false).size(), "switch off: as 0291");
        List<MrzZone.Zone> zones = MrzZone.find(text, true);
        assertEquals(1, zones.size());
        assertEquals("K0Z12345<" + cd("K0Z12345<"), at(text, zones.get(0).number()));
        assertEquals("880229", at(text, zones.get(0).birth()));
    }

    @Test
    @DisplayName("0302: fillers read as lower-case letters or marks, a line two long: read as fillers with the switch on")
    void fillersReadAsLetters() {
        String[] l = card();
        String first = l[0].substring(0, 20) + "cee<k#" + l[0].substring(26) + "<<";
        String third = l[2].substring(0, 25) + "ccccc";
        String text = first + "\n" + l[1] + "\n" + third;
        assertEquals(0, MrzZone.find(text, false).size());
        MrzZone.Zone zone = MrzZone.find(text, true).get(0);
        assertEquals("K0Z12345<" + cd("K0Z12345<"), at(text, zone.number()));
        assertEquals(List.of(), zone.personal(), "the fillers hold no national number");
    }

    @Test
    @DisplayName("0302: a filler beside the nationality read as a letter: the composite passes with it read as a filler")
    void loneLetterInOptionalData() {
        String[] l = card();
        String second = l[1].substring(0, 18) + "S" + l[1].substring(19);
        String text = l[0] + "\n" + second + "\n" + l[2];
        assertEquals(0, MrzZone.find(text, false).size());
        List<MrzZone.Zone> zones = MrzZone.find(text, true);
        assertEquals(1, zones.size());
        assertEquals("K0Z12345<" + cd("K0Z12345<"), at(text, zones.get(0).number()));
        assertEquals(List.of(), zones.get(0).personal(), "the letter is no national number");
    }

    @Test
    @DisplayName("0302: a misread the check digits cover is still no zone with the switch on")
    void tolerantStillAsksEveryDigit() {
        String good = td1("I<", "K0Z12345", "", "880229", "290101", "4401235550");
        String[] lines = good.split("\n");
        int[][] places = {{0, 7}, {1, 2}, {1, 10}, {1, 20}, {0, 16}};
        for (int[] place : places) {
            char[] line = lines[place[0]].toCharArray();
            char was = line[place[1]];
            line[place[1]] = was == '7' ? '1' : '7';
            String[] changed = lines.clone();
            changed[place[0]] = new String(line);
            assertEquals(0, MrzZone.find(String.join("\n", changed), true).size(),
                    "changed line " + place[0] + " character " + place[1]);
        }
        // a letter inside the number read for a digit: not a filler, and the number's digit fails.
        char[] first = lines[0].toCharArray();
        first[6] = 'B';
        assertEquals(0, MrzZone.find(new String(first) + "\n" + lines[1] + "\n" + lines[2], true).size());
        // three lines short by three: too far off.
        String[] l = card();
        assertEquals(0, MrzZone.find(l[0].substring(0, 27) + "\n" + l[1] + "\n" + l[2], true).size());
        // a short line that ends in a character, not a filler: not padded.
        assertEquals(0, MrzZone.find(l[0] + "\n" + l[1].substring(1) + "\n" + l[2], true).size());
    }

    @Test
    @DisplayName("0302: ordinary text lines of zone length are no zone with the switch on")
    void ordinaryTextIsNoZone() {
        String text = "Ich bestaetige die Angaben im Ausweis\nIdentitaetskarte des Inhabers hier\nunterschrieben am ersten Tag ok\n"
                + "I certify the holder's identity card\nnumber and date of birth are correct\n";
        assertEquals(0, MrzZone.find(text, true).size());
    }

    @Test
    @DisplayName("0302: a TD3 passport line read one filler long: confirmed with the switch on, not off")
    void td3OneFillerLong() {
        String good = td3("P<", "ZX1234567", "850315", "310101", "");
        String[] lines = good.split("\n");
        String text = lines[0] + "<\n" + lines[1];
        assertEquals(0, MrzZone.find(text, false).size());
        assertEquals("ZX1234567" + cd("ZX1234567"), at(text, MrzZone.find(text, true).get(0).number()));
    }

    @Test
    @DisplayName("0323: the known lines: a covered value's characters stand in as COVERED, every other position as read")
    void knownLines() {
        String text = "IDENTITY CARD\n" + td1("I<", "K0Z12345", "", "880229", "290101", "4401235550") + "\n";
        MrzZone.Zone zone = MrzZone.find(text).get(0);
        List<String> known = MrzZone.knownLines(text, zone);
        String[] lines = text.split("\n");
        assertEquals(3, known.size());
        char c = MrzZone.COVERED;
        String numberFillerAndCheckDigit = String.valueOf(c).repeat(10);
        assertEquals("I<XXA" + numberFillerAndCheckDigit + lines[1].substring(15), known.get(0),
                "the number covered through its check digit");
        assertEquals(String.valueOf(c).repeat(6) + lines[2].substring(6, 18) + String.valueOf(c).repeat(10)
                + lines[2].substring(28), known.get(1), "birth date and the optional national number covered");
        assertEquals(lines[3], known.get(2), "names: all known");
        // OCR's filler misreads (0302) read back as fillers; spaces and guillemets as the zone holds them.
        String odd = text.replace("SAMPLE<<ALEX", "SAMPLE« <ALEX").replace("XXA<", "XXAc");
        List<MrzZone.Zone> tolerant = MrzZone.find(odd, true);
        if (!tolerant.isEmpty()) {
            for (String line : MrzZone.knownLines(odd, tolerant.get(0))) {
                assertTrue(line.matches("[A-Z0-9<\u0000]+"), line.replace(c, '#'));
            }
        }
    }
}
