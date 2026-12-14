package com.securedoc.platform.application.detection.suspects;

import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.suspects.SuspectList.Source;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0336: the suspect list (made-up values only). Plain-text pages: a word's box is its row and columns. */
class SuspectListTest {

    private static List<String> texts(List<Suspect> list) {
        return list.stream().map(Suspect::text).toList();
    }

    @Test
    @DisplayName("A number of 4+ digits is a suspect; words without one are not")
    void numberRuns() {
        List<Suspect> list = SuspectList.of(PageWords.fromText("Social Security No. 123-45-6789\nName Alex Sample"),
                true, List.of());
        assertEquals(List.of("123-45-6789"), texts(list));
        assertEquals(Source.RUN, list.get(0).source());
        assertEquals(1, list.get(0).id());
    }

    @Test
    @DisplayName("A number in spaced groups is one suspect, the whole value (its groups join it)")
    void groupsJoinTheWholeValue() {
        List<Suspect> list = SuspectList.of(PageWords.fromText("Card 4111 1111 1111 1111"), true, List.of());
        assertEquals(List.of("4111 1111 1111 1111"), texts(list));
    }

    @Test
    @DisplayName("A date in words or digits is a suspect")
    void dates() {
        List<Suspect> list = SuspectList.of(PageWords.fromText("Born Jan 5, 1980\nSigned 03/04/21"), true, List.of());
        assertEquals(List.of("Jan 5, 1980", "03/04/21"), texts(list));
    }

    @Test
    @DisplayName("A run never spans two rows")
    void oneRowOnly() {
        List<Suspect> list = SuspectList.of(PageWords.fromText("Ref 12\n34 Main"), true, List.of());
        assertTrue(list.isEmpty(), "two digits on each row: no run of 4 digits on one row");
    }

    @Test
    @DisplayName("A short number (fewer than 4 digits) is no suspect")
    void shortNumbers() {
        assertTrue(SuspectList.of(PageWords.fromText("Unit 12 Floor 3"), true, List.of()).isEmpty());
    }

    @Test
    @DisplayName("A placed finding with no run at its place is a suspect of its own, with the page text there")
    void findingWithoutARun() {
        PageWords page = PageWords.fromText("Name Alex Sample");
        ValuePlace name = ValuePlace.ofBox(5, 0, 11, 1);
        List<Suspect> list = SuspectList.of(page, true, List.of(name));
        assertEquals(1, list.size());
        assertEquals(Source.FINDING, list.get(0).source());
        assertEquals("Alex Sample", list.get(0).text());
    }

    @Test
    @DisplayName("A placed finding over a run joins the run (one suspect per place)")
    void findingJoinsItsRun() {
        PageWords page = PageWords.fromText("SSN 123-45-6789");
        List<Suspect> list = SuspectList.of(page, true, List.of(ValuePlace.ofBox(4, 0, 11, 1)));
        assertEquals(1, list.size());
        assertEquals(Source.RUN, list.get(0).source());
    }

    @Test
    @DisplayName("A placed finding joins its run by the page text's offsets, whatever its box says")
    void findingJoinsItsRunByOffsets() {
        String text = "SSN 123-45-6789";
        PageWords page = PageWords.fromText(text);
        ValuePlace finding = new ValuePlace(4, 15, 0.9, 0.9, 0.05, 0.01, false);
        List<Suspect> list = SuspectList.of(page, true, List.of(finding));
        assertEquals(1, list.size());
        assertEquals(Source.RUN, list.get(0).source());
    }

    @Test
    @DisplayName("Every field of a confirmed zone is a suspect with the zone's kind")
    void zoneFields() {
        String text = "PASSPORT\n" + td3("ZX1234567", "850315", "310101");
        List<Suspect> list = SuspectList.of(PageWords.fromText(text), true, List.of());
        List<Suspect> zone = list.stream().filter(s -> s.source() == Source.ZONE).toList();
        assertEquals(List.of("ZX1234567", "850315"), zone.stream().map(Suspect::text).toList());
        assertEquals(EntityType.PASSPORT_NUMBER, zone.get(0).zoneKind());
        assertEquals(EntityType.DATE_OF_BIRTH, zone.get(1).zoneKind());
    }

    @Test
    @DisplayName("Ids follow reading order, from 1")
    void readingOrder() {
        List<Suspect> list = SuspectList.of(PageWords.fromText("A 1111-2222 B 3333-4444\nC 5555-6666"), true, List.of());
        assertEquals(List.of("1111-2222", "3333-4444", "5555-6666"), texts(list));
        assertEquals(List.of(1, 2, 3), list.stream().map(Suspect::id).toList());
    }

    @Test
    @DisplayName("A suspect's text never appears in its toString (it may be a value)")
    void noValueInToString() {
        Suspect s = SuspectList.of(PageWords.fromText("SSN 123-45-6789"), true, List.of()).get(0);
        assertFalse(s.toString().contains("6789"));
    }

    // A made-up TD3 passport zone (ICAO 9303 check digits written again here, as MrzZoneTest does).
    private static String td3(String number, String birth, String expiry) {
        String l1 = pad("P<XXASAMPLE<<ALEX", 44);
        String num = pad(number, 9);
        String pers = pad("", 14);
        String body = num + cd(num) + "XXA" + birth + cd(birth) + "F" + expiry + cd(expiry) + pers + "<";
        String composite = body.substring(0, 10) + body.substring(13, 20) + body.substring(21, 43);
        return l1 + "\n" + body + cd(composite);
    }

    private static String pad(String s, int length) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < length) b.append('<');
        return b.toString();
    }

    private static char cd(String characters) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < characters.length(); i++) {
            char c = characters.charAt(i);
            int v = Character.isDigit(c) ? c - '0' : c == '<' ? 0 : c - 'A' + 10;
            sum += v * weights[i % 3];
        }
        return (char) ('0' + sum % 10);
    }
}
