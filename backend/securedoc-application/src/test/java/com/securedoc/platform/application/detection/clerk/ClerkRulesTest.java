package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.detection.clerk.ClerkRules.Answer;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Decision;
import com.securedoc.platform.application.detection.clerk.ClerkRules.Outcome;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.suspects.SuspectList;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Task 0336: the clerk's rules (PoC 0329d with the 12 Dec kind-by-shape rule). Made-up values only. */
class ClerkRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 12);
    private static final Set<EntityType> V6_ON = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
            EntityType.CREDIT_CARD_NUMBER, EntityType.CVV, EntityType.PIN, EntityType.BANK_ROUTING_NUMBER,
            EntityType.BANK_ACCOUNT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER, EntityType.CREDIT_SCORE);
    private static final Set<EntityType> ALL_ON = EnumSet.copyOf(ClerkRules.SENSITIVE);

    /** Decides the item at {@code value}, every suspect on the page answered {@code kind}. */
    private static Decision decide(String text, String value, EntityType itemKind, String kind, Set<EntityType> on) {
        PageWords page = PageWords.fromText(text);
        List<Suspect> all = SuspectList.of(page, true, List.of());
        Map<Integer, Answer> answers = new HashMap<>();
        for (Suspect s : all) answers.put(s.id(), new Answer(s.id(), kind, "made up"));
        return ClerkRules.decide(itemKind, place(text, value), page, all, answers, on, TODAY);
    }

    private static ValuePlace place(String text, String value) {
        int at = text.indexOf(value);
        return ValuePlace.ofText(at, at + value.length());
    }

    @Test
    @DisplayName("An SSN under its own label: covered, proof OWN_LABEL")
    void ownLabelCovers() {
        Decision d = decide("Social Security No. 412-55-7531", "412-55-7531", EntityType.SSN, "SSN", V6_ON);
        assertEquals(new Decision(Outcome.COVER, EntityType.SSN, "OWN_LABEL"), d);
    }

    @Test
    @DisplayName("An SSN's shape with no label: a person (a shape alone never proves)")
    void shapeAloneIsNoProof() {
        Decision d = decide("Notes 412-55-7531", "412-55-7531", EntityType.SSN, "SSN", V6_ON);
        assertEquals(new Decision(Outcome.PERSON, EntityType.SSN, "NO_PROOF"), d);
    }

    @Test
    @DisplayName("12 Dec: a 9xx value under an SSN caption is an ITIN by its shape; with ITIN off, never covered")
    void kindByShapeThenSwitch() {
        String text = "Social Security No. 912-75-1234";
        assertEquals(new Decision(Outcome.PERSON, EntityType.ITIN, "KIND_OFF"),
                decide(text, "912-75-1234", EntityType.SSN, "SSN", V6_ON));
        // With ITIN on, the same value is an ITIN, and the caption does not make it an SSN.
        Decision on = decide(text, "912-75-1234", EntityType.SSN, "SSN", ALL_ON);
        assertEquals(EntityType.ITIN, on.kind());
    }

    @Test
    @DisplayName("A switched-off kind is never covered, whatever the caption says")
    void offKindNeverCovered() {
        Decision d = decide("Passport No. 912345678", "912345678", EntityType.PASSPORT_NUMBER, "passport", V6_ON);
        assertEquals(Outcome.PERSON, d.outcome());
        assertEquals("KIND_OFF", d.why());
    }

    @Test
    @DisplayName("13 Dec (fs1w-43): TIN, soc. sec. #, SS No. name an SSN; EIN an employer's number; routing is no TIN")
    void taxpayerWords() {
        for (String w : new String[]{"TIN", "Recipient's TIN", "soc. sec. #", "soc_sec", "SS No.", "taxpayer id"}) {
            assertEquals(EntityType.SSN, ClerkRules.kindOf(w), w);
        }
        assertEquals(EntityType.EIN, ClerkRules.kindOf("EIN"));
        assertEquals(EntityType.EIN, ClerkRules.kindOf("employer identification number"));
        assertEquals(EntityType.BANK_ROUTING_NUMBER, ClerkRules.kindOf("routing"));
        assertNull(ClerkRules.kindOf("printing"));
    }

    @Test
    @DisplayName("13 Dec (fs1w-43): the clerk names the recipient's SSN \"TIN\" beside another label: never kept")
    void aTinAnswerIsNeverAKeep() {
        Decision d = decide("Ref 412-55-7531", "412-55-7531", EntityType.SSN, "TIN", V6_ON);
        assertEquals(Outcome.PERSON, d.outcome(), d.toString());
        assertEquals(EntityType.SSN, d.kind());
    }

    @Test
    @DisplayName("13 Dec: a kind word naming a non-sensitive thing may keep; any other word goes to a person")
    void onlyAKnownNonSensitiveThingMayKeep() {
        assertEquals(new Decision(Outcome.KEEP, EntityType.SSN, "OTHER_LABEL"),
                decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN, "customer service reference", V6_ON));
        assertEquals(new Decision(Outcome.KEEP, EntityType.SSN, "OTHER_LABEL"),
                decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN, "file_number", V6_ON));
        for (String w : new String[]{"date", "number", "identifier", "something else"}) {
            Decision d = decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN, w, V6_ON);
            assertEquals(Outcome.PERSON, d.outcome(), w);
            assertEquals("KIND_NOT_RECOGNISED", d.why(), w);
        }
    }

    @Test
    void aKeepWordThatNamesAKindTheEntityHasOnIsNoKeep() {
        // C's second look (13 Dec 15:47): "phone number" keeps only where phones are not covered; likewise a member or
        // plan number where medical records are, and a zip code where addresses are.
        assertEquals(Outcome.KEEP, decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN,
                "phone number", V6_ON).outcome(), "phones off: kept as before");
        java.util.Set<EntityType> phonesOn = java.util.EnumSet.copyOf(V6_ON);
        phonesOn.add(EntityType.PHONE_NUMBER);
        Decision phone = decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN, "phone number", phonesOn);
        assertEquals(new Decision(Outcome.PERSON, null, "KIND_NOT_RECOGNISED"), phone);
        java.util.Set<EntityType> medicalOn = java.util.EnumSet.copyOf(V6_ON);
        medicalOn.add(EntityType.MEDICAL_RECORD);
        assertEquals(Outcome.PERSON, decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN,
                "member id", medicalOn).outcome());
        assertEquals(Outcome.KEEP, decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN,
                "confirmation number", medicalOn).outcome(), "other keep words unchanged");
        assertEquals(EntityType.MEDICAL_RECORD, ClerkRules.kindOf("medical record number"));
        assertEquals(EntityType.MEDICAL_RECORD, ClerkRules.kindOf("MRN"));
        // C's second look (16:30): the entity's kinds unknown, a keep-while-off word keeps nothing (to a person).
        org.junit.jupiter.api.Assertions.assertFalse(ClerkRules.notSensitiveThing("phone number", null));
    }

    @Test
    @DisplayName("Not sensitive, and another label claims the value: kept, OTHER_LABEL")
    void otherLabelKeeps() {
        Decision d = decide("Reference No. 412-55-7531", "412-55-7531", EntityType.SSN, "not_sensitive", V6_ON);
        assertEquals(new Decision(Outcome.KEEP, EntityType.SSN, "OTHER_LABEL"), d);
    }

    @Test
    @DisplayName("Not sensitive with no proof: a person, KEEP_NO_PROOF")
    void keepNeedsProof() {
        Decision d = decide("Notes 412-55-7531", "412-55-7531", EntityType.SSN, "not_sensitive", V6_ON);
        assertEquals(new Decision(Outcome.PERSON, null, "KEEP_NO_PROOF"), d);
    }

    @Test
    @DisplayName("Not sensitive, but a sensitive kind's own label is at the value: never kept")
    void ownLabelRefusesAKeep() {
        Decision d = decide("Social Security No. 412-55-7531", "412-55-7531", EntityType.SSN, "not_sensitive", V6_ON);
        assertEquals(Outcome.PERSON, d.outcome());
    }

    @Test
    @DisplayName("Already masked by the sender: kept, MASKED")
    void maskedKeeps() {
        Decision d = decide("Notes XXX-XX-7531", "XXX-XX-7531", EntityType.SSN, "not_sensitive", V6_ON);
        // XXX-XX-7531 holds 4 digits: a suspect run of its own.
        assertEquals(new Decision(Outcome.KEEP, EntityType.SSN, "MASKED"), d);
    }

    @Test
    @DisplayName("A 4-digit group of a card number is never kept on its own")
    void groupOfALongerNumber() {
        String text = "Reference No. 4111 1111 1111 1234";
        PageWords page = PageWords.fromText(text);
        List<Suspect> all = SuspectList.of(page, true, List.of());
        Map<Integer, Answer> answers = new HashMap<>();
        for (Suspect s : all) answers.put(s.id(), new Answer(s.id(), "not_sensitive", "made up"));
        int at = text.lastIndexOf("1234");
        Decision d = ClerkRules.decide(EntityType.CREDIT_CARD_NUMBER, ValuePlace.ofText(at, at + 4), page, all,
                answers, V6_ON, TODAY);
        assertEquals(Outcome.PERSON, d.outcome());
    }

    @Test
    @DisplayName("A date under an expiry caption: kept (the caption is another kind's label, tried before the date role)")
    void expiryDateKeeps() {
        Decision d = decide("Date of expiration 05/03/2031", "05/03/2031", EntityType.DATE_OF_BIRTH, "not_sensitive",
                V6_ON);
        assertEquals(new Decision(Outcome.KEEP, EntityType.DATE_OF_BIRTH, "OTHER_LABEL"), d);
    }

    @Test
    @DisplayName("A zone field whose zone checked: covered, ZONE_CHECK; a zone field named as another kind: a person")
    void zoneField() {
        String text = "PASSPORT\n" + td3("ZX1234567", "850315", "310101");
        PageWords page = PageWords.fromText(text);
        List<Suspect> all = SuspectList.of(page, true, List.of());
        Suspect number = all.stream().filter(s -> s.zoneKind() == EntityType.PASSPORT_NUMBER).findFirst().orElseThrow();
        Map<Integer, Answer> answers = new HashMap<>();
        for (Suspect s : all) answers.put(s.id(), new Answer(s.id(), "passport", "made up"));
        assertEquals(new Decision(Outcome.COVER, EntityType.PASSPORT_NUMBER, "ZONE_CHECK"),
                ClerkRules.decide(EntityType.PASSPORT_NUMBER, number.place(), page, all, answers, ALL_ON, TODAY));
        answers.put(number.id(), new Answer(number.id(), "SSN", "made up"));
        assertEquals(new Decision(Outcome.PERSON, EntityType.SSN, "NO_PROOF"),
                ClerkRules.decide(EntityType.PASSPORT_NUMBER, number.place(), page, all, answers, ALL_ON, TODAY));
    }

    @Test
    @DisplayName("No answer, not answered, unreadable, no suspect there: a person with that reason")
    void personReasons() {
        String text = "Social Security No. 412-55-7531";
        PageWords page = PageWords.fromText(text);
        List<Suspect> all = SuspectList.of(page, true, List.of());
        ValuePlace at = place(text, "412-55-7531");
        assertEquals("NO_ANSWER", ClerkRules.decide(EntityType.SSN, at, page, all, null, V6_ON, TODAY).why());
        assertEquals("NOT_ANSWERED", ClerkRules.decide(EntityType.SSN, at, page, all, Map.of(), V6_ON, TODAY).why());
        Map<Integer, Answer> unreadable = Map.of(1, new Answer(1, "unreadable", ""));
        assertEquals("UNREADABLE", ClerkRules.decide(EntityType.SSN, at, page, all, unreadable, V6_ON, TODAY).why());
        assertEquals("NO_SUSPECT_THERE",
                ClerkRules.decide(EntityType.SSN, place(text, "Social"), page, all, unreadable, V6_ON, TODAY).why());
    }

    @Test
    @DisplayName("A kind word that is no sensitive kind is tried as not sensitive")
    void kindWords() {
        assertEquals(EntityType.ITIN, ClerkRules.kindOf("ITIN"));
        assertEquals(EntityType.SSN, ClerkRules.kindOf("Social Security Number"));
        assertEquals(EntityType.CREDIT_CARD_NUMBER, ClerkRules.kindOf("card number"));
        assertEquals(EntityType.CVV, ClerkRules.kindOf("security code"));
        assertNull(ClerkRules.kindOf("not_sensitive"));
        assertNull(ClerkRules.kindOf("phone"));
    }

    @Test
    @DisplayName("An answer's toString holds no reason text")
    void answerToString() {
        assertEquals("Answer[3 SSN]", new Answer(3, "SSN", "the caption says 412-55-7531").toString());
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
