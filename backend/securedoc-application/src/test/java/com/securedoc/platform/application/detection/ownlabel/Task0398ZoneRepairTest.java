package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0398 (design chat 14 Dec 02:00): OCR's misreadings that left a foreign ID's zone unconfirmed, so its number stayed
 * whole inside a zone word (ts1w-08/21/36/46 stopped by the check of the redacted copy; fs1w-10 left as proposed). The
 * repair ({@code securedoc.detection.mrz-zone-repair.enabled}) reads them back; every check digit must still pass.
 * Synthetic zones (made-up values, check digits computed here) with the shapes the round's readings had.
 */
class Task0398ZoneRepairTest {

    @AfterEach
    void off() {
        MrzZone.repair(false);
        MrzZone.numberCheck(false);
    }

    // ---- ICAO 9303 check digit ----
    private static int value(char c) {
        if (c == '<') return 0;
        if (Character.isDigit(c)) return c - '0';
        return c - 'A' + 10;
    }

    private static char check(String s) {
        int[] w = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < s.length(); i++) sum += value(s.charAt(i)) * w[i % 3];
        return (char) ('0' + sum % 10);
    }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append('<');
        return b.toString();
    }

    /** A 9-character ID number whose check digit is 0 (the ts1w-08 shape: "0" read as "O"). */
    private static String numberCheckingTo0() {
        for (char last = '0'; last <= '9'; last++) {
            String n = "V41QK7RY" + last;
            if (check(n) == '0') return n;
        }
        throw new AssertionError("no number");
    }

    /** A TD1 card's three lines, every check digit right. */
    private static String[] td1(String number) {
        String l1 = pad("I<UTO" + number + check(number), 30);
        String birth = "510425", expiry = "300513";
        String l2head = birth + check(birth) + "F" + expiry + check(expiry) + "UTO";
        String l2 = pad(l2head, 29);
        String composite = l1.substring(5, 30) + l2.substring(0, 7) + l2.substring(8, 15) + l2.substring(18, 29);
        l2 = l2 + check(composite);
        String l3 = pad("MUSTERFRAU<<ERIKA", 30);
        return new String[]{l1, l2, l3};
    }

    /** A TD3 passport's two lines, every check digit right; the number holds a filler (the fs1w-10 shape). */
    private static String[] td3() {
        String number = "XK731906<";
        String birth = "620817", expiry = "310203";
        String l2 = number + check(number) + "UTO" + birth + check(birth) + "M" + expiry + check(expiry);
        l2 = pad(l2, 42) + "<";
        l2 = l2 + check(l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 43));
        String l1 = pad("P<UTOBEISPIELMANN<<JONAS<K", 44);
        return new String[]{l1, l2};
    }

    private static String page(String... lines) {
        return "PERSONALAUSWEIS\n" + String.join("\n", lines) + "\nSignature\n";
    }

    /** The passport's second line with one birth digit misread: the birth's and the final check digits fail. */
    private static String[] passportWithAMisreadBirthDigit() {
        String[] z = td3();
        char was = z[1].charAt(14);
        z[1] = z[1].substring(0, 14) + (was == '3' ? '8' : '3') + z[1].substring(15);
        return z;
    }

    @Test
    void aPassportWhoseNumberKeepsItsCheckDigitIsAZoneWithTheNumberCheck() {
        String text = page(passportWithAMisreadBirthDigit());
        MrzZone.repair(true);
        assertEquals(List.of(), MrzZone.find(text, true), "off: the failing birth check leaves no zone");
        MrzZone.numberCheck(true);
        List<MrzZone.Zone> zones = MrzZone.find(text, true);
        assertEquals(1, zones.size());
        assertEquals(EntityType.PASSPORT_NUMBER, zones.get(0).number().kind());
        assertEquals("XK731906", zones.get(0).number().value());
        assertEquals(List.of(), MrzZone.find(text, false), "the strict reading still asks every check digit");
    }

    @Test
    void aBirthDateLetterInANumberCheckZoneIsReadAsItsDigitOrNoZone() {
        String[] z = td3();
        z[1] = z[1].substring(0, 14) + "B" + z[1].substring(15);
        MrzZone.repair(true);
        MrzZone.numberCheck(true);
        List<MrzZone.Zone> zones = MrzZone.find(page(z), true);
        assertEquals(1, zones.size());
        assertEquals("680817", zones.get(0).birth().value(), "B read as 8");
        z[1] = z[1].substring(0, 14) + "X" + z[1].substring(15);
        assertEquals(List.of(), MrzZone.find(page(z), true), "a letter that is no digit's look-alike");
    }

    @Test
    void aZoneWhoseNumberFailsItsCheckDigitIsNoZoneEvenWithTheNumberCheck() {
        String[] z = passportWithAMisreadBirthDigit();
        char was = z[1].charAt(2);
        z[1] = z[1].substring(0, 2) + (was == '7' ? 'Q' : '7') + z[1].substring(3);
        MrzZone.repair(true);
        MrzZone.numberCheck(true);
        assertEquals(List.of(), MrzZone.find(page(z), true));
        String[] card = td1(numberCheckingTo0());
        card[1] = card[1].substring(0, 2) + (card[1].charAt(2) == '3' ? '8' : '3') + card[1].substring(3);
        assertEquals(List.of(), MrzZone.find(page(card), true), "an ID card's zone is not read by its number alone");
    }

    @Test
    void aCheckDigitReadAsTheLetterOIsReadBackOnlyWithTheRepair() {
        String number = numberCheckingTo0();
        String[] z = td1(number);
        String misread = z[0].substring(0, 14) + "O" + z[0].substring(15);
        String text = page(misread, z[1], z[2]);

        assertEquals(List.of(), MrzZone.find(text, true), "off: no zone, as in ts1w-08");
        MrzZone.repair(true);
        List<MrzZone.Zone> zones = MrzZone.find(text, true);
        assertEquals(1, zones.size());
        assertEquals(EntityType.NATIONAL_ID_NUMBER, zones.get(0).number().kind());
        assertEquals(number, zones.get(0).number().value());
        assertEquals(number, text.substring(zones.get(0).number().start(), zones.get(0).number().end()));
        assertEquals("510425", zones.get(0).birth().value());
        assertEquals(List.of(), MrzZone.find(text, false), "the strict reading never repairs");
    }

    @Test
    void aFillerDroppedBeforeTheLastCheckDigitIsPutBack() {
        String[] z = td1(numberCheckingTo0());
        String shortSecond = z[1].substring(0, 20) + z[1].substring(21); // 29: one filler of the run gone
        String text = page(z[0], shortSecond, z[2]);

        assertEquals(List.of(), MrzZone.find(text, true), "off: no zone, as in ts1w-21/36/46");
        MrzZone.repair(true);
        List<MrzZone.Zone> zones = MrzZone.find(text, true);
        assertEquals(1, zones.size());
        assertEquals("510425", text.substring(zones.get(0).birth().start(), zones.get(0).birth().end()));
    }

    @Test
    void aPassportsShortFirstLineIsPaddedAndItsShortSecondLineRepaired() {
        String[] z = td3();
        String shortFirst = z[0].substring(0, 38); // OCR dropped 6 end fillers
        String shortSecond = z[1].substring(0, 42) + z[1].substring(43); // 43: the personal check's filler gone
        String text = page(shortFirst, shortSecond);

        assertEquals(List.of(), MrzZone.find(text, true), "off: no zone, as in fs1w-10");
        MrzZone.repair(true);
        List<MrzZone.Zone> zones = MrzZone.find(text, true);
        assertEquals(1, zones.size());
        assertEquals(EntityType.PASSPORT_NUMBER, zones.get(0).number().kind());
        assertEquals("XK731906", zones.get(0).number().value());
        assertEquals("620817", zones.get(0).birth().value());
    }

    @Test
    void aMisreadDigitOfTheNumberStaysNoZone() {
        String number = numberCheckingTo0();
        String[] z = td1(number);
        char wrong = z[0].charAt(8) == '7' ? '1' : '7';
        String misread = z[0].substring(0, 8) + wrong + z[0].substring(9); // ts1w-58: a digit of the number misread
        MrzZone.repair(true);
        assertEquals(List.of(), MrzZone.find(page(misread, z[1], z[2]), true));
    }

    @Test
    void aLetterAtACheckPlaceThatReadsAsTheWrongDigitStaysNoZone() {
        String[] z = td1(numberCheckingTo0());
        String misread = z[0].substring(0, 14) + "B" + z[0].substring(15); // B reads as 8, the check is 0
        MrzZone.repair(true);
        assertEquals(List.of(), MrzZone.find(page(misread, z[1], z[2]), true));
    }

    @Test
    void aShortFirstLineIsNeverPaddedForAnIdCardOrBelowTenCharacters() {
        String[] z = td3();
        MrzZone.repair(true);
        assertEquals(List.of(), MrzZone.find(page(z[0].substring(0, 9), z[1]), true), "9 characters: too short");
        String[] card = td1(numberCheckingTo0());
        String shortFirst = card[0].substring(0, 20); // TD1's first line holds check digits: never padded far
        assertEquals(List.of(), MrzZone.find(page(shortFirst, card[1], card[2]), true));
    }

    @Test
    void aRightZoneReadsTheSameWithTheRepairOnAndOff() {
        String[] z = td1(numberCheckingTo0());
        String text = page(z);
        List<MrzZone.Zone> off = MrzZone.find(text, true);
        MrzZone.repair(true);
        List<MrzZone.Zone> on = MrzZone.find(text, true);
        assertEquals(1, off.size());
        assertEquals(off.get(0).number(), on.get(0).number());
        assertEquals(off.get(0).birth(), on.get(0).birth());
        assertTrue(on.get(0).personal().isEmpty());
    }
}
