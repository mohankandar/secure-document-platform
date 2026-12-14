package com.securedoc.platform.application.redaction.service;

import com.securedoc.platform.application.detection.ownlabel.MrzZone;
import org.junit.jupiter.api.Test;

import com.securedoc.platform.domain.finding.EntityType;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0390 (design chat 13 Dec 22:37; v6e-06 on Lambda): a confirmed zone's document-number field is marked covered in
 * the zone's known lines only when a confirmed finding reaches it (the switch on). Made-up passport (TD3).
 */
class Task0390ZoneNumberFieldTest {

    static final String NUMBER = "512345678";
    /** The policy's kinds: passport numbers off (v6e), and on. */
    static final Set<EntityType> PASSPORTS_OFF = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
            EntityType.DRIVERS_LICENSE_NUMBER);
    static final Set<EntityType> PASSPORTS_ON = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
            EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER);
    static final String BIRTH = "750412";

    static String[] zone(String personal) {
        String l1 = pad("P<USADOE<<JANE<ANN", 44);
        String p = pad(personal, 14);
        String expiry = "300101";
        String l2 = NUMBER + cd(NUMBER) + "USA" + BIRTH + cd(BIRTH) + "F" + expiry + cd(expiry) + p + cd(p);
        String composite = l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 43);
        return new String[]{l1, l2 + cd(composite)};
    }

    static String original(String personal) {
        String[] z = zone(personal);
        return "PASSPORT\nSurname DOE\n" + z[0] + "\n" + z[1] + "\n";
    }

    private static int[] rangeOf(String text, String value, int line2Start) {
        int s = text.indexOf(value, line2Start);
        return new int[]{s, s + value.length()};
    }

    @Test
    void theNumberFieldIsMarkedOnlyWhereACoverReachesIt() {
        String text = original("");
        List<MrzZone.Zone> zones = MrzZone.find(text);
        assertEquals(1, zones.size(), "confirmed (every check digit passes)");
        int line2 = text.indexOf(zone("")[1]);
        int[] birth = rangeOf(text, BIRTH, line2 + 13);
        int[] number = rangeOf(text, NUMBER, line2);

        // Switch off (no ranges given): the number is always marked, as before 0390.
        String off = DocumentRedactionService.zoneLines(text, birth[0], birth[1], zones, null, PASSPORTS_OFF).get(1);
        assertEquals(MrzZone.COVERED, off.charAt(0), "off: marked as before");

        // On, passports off (only the date of birth covered): the number is the zone's own position.
        String on = DocumentRedactionService.zoneLines(text, birth[0], birth[1], zones, List.of(birth), PASSPORTS_OFF)
                .get(1);
        assertTrue(on.startsWith(NUMBER), "on, number not covered: readable in the known line");
        assertEquals(MrzZone.COVERED, on.charAt(13), "the date of birth stays marked");

        // On, passports ON (the number covered too): marked, so the zone never explains the number away (leak direction).
        String covered = DocumentRedactionService.zoneLines(text, birth[0], birth[1], zones, List.of(birth, number),
                PASSPORTS_ON).get(1);
        assertEquals(MrzZone.COVERED, covered.charAt(0), "on, number covered: still marked");
        assertFalse(covered.contains(NUMBER));

        // C's review (22:53): passports on, but no text finding reaches the number (a box-only finding, another
        // reading, a miss): still marked, so a readable number is never explained away (held as before).
        String notFound = DocumentRedactionService.zoneLines(text, birth[0], birth[1], zones, List.of(birth),
                PASSPORTS_ON).get(1);
        assertEquals(MrzZone.COVERED, notFound.charAt(0), "passports on, number not found as text: still marked");

        // The policy unknown: marked (fail closed).
        assertEquals(MrzZone.COVERED, DocumentRedactionService.zoneLines(text, birth[0], birth[1], zones,
                List.of(birth), null).get(1).charAt(0), "kinds unknown: marked");
    }

    @Test
    void personalDataHoldingADigitStaysMarked() {
        String text = original("123456789");
        List<MrzZone.Zone> zones = MrzZone.find(text);
        assertEquals(1, zones.size());
        int line2 = text.indexOf(zone("123456789")[1]);
        int[] birth = rangeOf(text, BIRTH, line2 + 13);
        String on = DocumentRedactionService.zoneLines(text, birth[0], birth[1], zones, List.of(birth), PASSPORTS_OFF)
                .get(1);
        assertEquals(MrzZone.COVERED, on.charAt(28), "the personal number is never the zone's own position");
    }

    private static String pad(String s, int length) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < length) b.append('<');
        return b.toString();
    }

    private static char cd(String characters) {
        return (char) ('0' + MrzZone.checkDigit(characters));
    }
}
