package com.securedoc.platform.domain.kinds;

import com.securedoc.platform.domain.business.RedactionCatalog;
import com.securedoc.platform.domain.business.RedactionCatalog.DetectionMethod;
import com.securedoc.platform.domain.business.RedactionStyle;
import com.securedoc.platform.domain.business.RegulationPack;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

import static com.securedoc.platform.domain.business.RedactionCatalog.DetectionMethod.AI;
import static com.securedoc.platform.domain.business.RedactionCatalog.DetectionMethod.AI_AND_PATTERN;
import static com.securedoc.platform.domain.business.RedactionCatalog.DetectionMethod.IMAGE;
import static com.securedoc.platform.domain.business.RedactionCatalog.DetectionMethod.PATTERN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0317: the kinds list as data; the catalog and the packs read from it and answer as before. */
class Task0317KindsListTest {

    private static final RedactionStyle FULL = RedactionStyle.REMOVE_FULLY;

    /** The catalog as task 0291 left it in code, before 0317 moved it to the list. */
    private static final List<RedactionCatalog.Entry> BEFORE_0317 = List.of(
            entry(EntityType.SSN, "Social Security Number", AI_AND_PATTERN, true, false, true),
            entry(EntityType.DATE_OF_BIRTH, "Date of birth", AI_AND_PATTERN, true, false, false),
            entry(EntityType.CREDIT_CARD_NUMBER, "Credit card number", AI_AND_PATTERN, true, true, false),
            entry(EntityType.CREDIT_SCORE, "Credit score", AI_AND_PATTERN, true, false, false),
            entry(EntityType.BANK_ACCOUNT_NUMBER, "Bank account number", AI_AND_PATTERN, false, false, true),
            entry(EntityType.ITIN, "ITIN", AI_AND_PATTERN, false, false, true),
            entry(EntityType.DRIVERS_LICENSE_NUMBER, "Driver’s license number", AI_AND_PATTERN, false, false, true),
            entry(EntityType.PASSPORT_NUMBER, "Passport number", AI_AND_PATTERN, false, false, true),
            entry(EntityType.NATIONAL_ID_NUMBER, "National ID number", PATTERN, true, false, true),
            entry(EntityType.CVV, "Card security code (CVV)", AI_AND_PATTERN, true, true, false),
            entry(EntityType.PIN, "PIN", AI_AND_PATTERN, true, true, false));

    @Test
    void theCatalogReadFromTheListAnswersAsBefore() {
        assertEquals(BEFORE_0317, RedactionCatalog.entries());
        assertTrue(KindsList.builtIn().version().matches("\\d{4}\\.\\d{1,2}\\.\\d+"));
    }

    @Test
    void thePacksReadFromTheListAnswerAsBefore() {
        assertEquals("GLBA / financial", RegulationPack.GLBA.displayName());
        assertEquals("Customer financial information: Social Security Numbers, ITINs, dates of birth, bank account "
                + "numbers, card numbers, card security codes, PINs, credit scores, driver’s license, passport and "
                + "national ID numbers.", RegulationPack.GLBA.covers());
        assertEquals("Payment card data: full card numbers, card security codes (CVV) and PINs. All three are locked "
                + "items, always removed in full.", RegulationPack.PCI_DSS.covers());
        assertEquals("Cardholder names, expiration dates and magnetic stripe data are not found.",
                RegulationPack.PCI_DSS.notCovered());
        assertEquals("Names, addresses, phone numbers, emails, medical record and health plan numbers, other dates, "
                + "photos and the remaining HIPAA identifiers are not found.", RegulationPack.HIPAA.notCovered());
        assertEquals("Federal court filings: Social Security and taxpayer numbers (SSN, ITIN), dates of birth, bank "
                + "account and card numbers. The rule allows the last four digits of these numbers; here never of a "
                + "card number, which is a locked item.", RegulationPack.FRCP_5_2.covers());
        assertEquals("Names (minors' names included) and employer numbers (EIN) are not found. A date of birth is "
                + "covered in full (the rule allows the year).", RegulationPack.FRCP_5_2.notCovered());
        assertEquals(java.util.Set.of(), RegulationPack.FRCP_5_2.suggested());
        for (RegulationPack pack : RegulationPack.values()) {
            assertEquals(pack == RegulationPack.FRCP_5_2, pack.secondCheck(), pack.name());
        }
    }

    @Test
    void theSuggestedSettingIsTheOwnersInstallSet() {
        // Owner 9 Dec 16:14: on at install, the Financial preset (PIN is locked, so on too).
        List<String> on = KindsList.builtIn().kinds().stream().filter(KindsList.Kind::suggested)
                .map(KindsList.Kind::key).toList();
        assertEquals(List.of("SSN", "DATE_OF_BIRTH", "CREDIT_CARD_NUMBER", "BANK_ACCOUNT_NUMBER", "ITIN",
                "DRIVERS_LICENSE_NUMBER", "PASSPORT_NUMBER", "NATIONAL_ID_NUMBER", "CVV", "PIN"), on);
    }

    @Test
    void aBirthDateListsItsOrdersPerCountryAndTheZoneReadsYearFirst() {
        KindsList.Kind dob = KindsList.builtIn().kind("DATE_OF_BIRTH").orElseThrow();
        assertEquals(List.of(KindsList.DateOrder.MDY), dob.dateOrders("US"));
        assertEquals(List.of(KindsList.DateOrder.DMY), dob.dateOrders("in"));
        assertEquals(List.of(KindsList.DateOrder.YMD), dob.dateOrders("MRZ"));
        assertEquals(List.of(KindsList.DateOrder.MDY, KindsList.DateOrder.DMY, KindsList.DateOrder.YMD),
                dob.dateOrders("ZZ"), "a country not listed allows every order the kind knows (either may match)");
    }

    @Test
    void aKindAddedAsDataOnlyIsReadWithoutItsOwnConstantAndStaysOutOfTheCatalog() throws IOException {
        Properties p = shipped();
        p.setProperty("kinds.order", p.getProperty("kinds.order") + "|MEDICAL_RECORD_NUMBER");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.name", "Medical record number");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.group", "health");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.detection", "pattern");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.finders", "pattern");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.proof", "label-only");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.shapes", "AA-N{6,8}");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.whose", "person");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.default", "off");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.suggested", "off");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.locked", "false");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.styles", "remove");
        p.setProperty("kind.MEDICAL_RECORD_NUMBER.presets", "HIPAA");
        KindsList list = KindsList.read(p);
        KindsList.Kind mrn = list.kind("MEDICAL_RECORD_NUMBER").orElseThrow();
        assertEquals(Optional.empty(), mrn.builtIn());
        assertTrue(list.preset("HIPAA").orElseThrow().kinds().contains("MEDICAL_RECORD_NUMBER"));
        assertEquals(KindsList.builtIn().kinds().size() + 1, list.kinds().size());
    }

    @Test
    void aBrokenListIsRefusedWhole() throws IOException {
        assertRefused("typo", p -> p.setProperty("kind.SSN.sugested", "on"));
        assertRefused("kind not ordered", p -> p.setProperty("kind.OTHER.name", "Other"));
        assertRefused("missing field", p -> p.remove("kind.SSN.whose"));
        assertRefused("unknown preset", p -> p.setProperty("kind.SSN.presets", "GLBA|NOPE"));
        assertRefused("locked turned off", p -> p.setProperty("kind.CVV.default", "off"));
        assertRefused("locked with last four", p -> p.setProperty("kind.PIN.styles", "remove|last-four"));
        assertRefused("bad shape", p -> p.setProperty("kind.SSN.shapes", "\\d{9}"));
        assertRefused("bad date order", p -> p.setProperty("kind.DATE_OF_BIRTH.dates", "US:MMDDYY"));
        assertRefused("bad plug-in name", p -> p.setProperty("kind.SSN.proof", "Luhn Check"));
        assertRefused("not a redaction kind", p -> p.setProperty("kinds.order", p.getProperty("kinds.order")
                + "|UNREAD_PAGE"));
        assertRefused("listed twice", p -> p.setProperty("kinds.order", p.getProperty("kinds.order") + "|SSN"));
        assertRefused("no version", p -> p.remove("list.version"));
        assertRefused("on or off", p -> p.setProperty("kind.SSN.suggested", "yes"));
        assertRefused("a kind's labels are its own", p -> p.setProperty("labels-of-no-kind", "BANK_ROUTING_NUMBER|SSN"));
        assertRefused("label key", p -> p.setProperty("labels-of-no-kind", "routing number"));
        // No preset suggests the case instructions any more: it served the names search, which is gone.
        assertRefused("no longer a preset field", p -> p.setProperty("preset.FRCP_5_2.suggests-document-context", "false"));
    }

    /** The numbers that left the kinds list keep their labels (no SSN under "Routing Number"), named in the list. */
    @Test
    void theRemovedNumbersKeepTheirLabelsAsDataWithNoKind() {
        KindsList list = KindsList.builtIn();
        assertEquals(java.util.Set.of("BANK_ROUTING_NUMBER", "EIN"), list.labelsOfNoKind());
        assertTrue(list.kind("BANK_ROUTING_NUMBER").isEmpty());
        assertTrue(list.kind("EIN").isEmpty());
    }

    @Test
    void theShapeNotationIsClosedAndMatchesWholeValuesOnly() {
        Pattern ssn = ShapeNotation.compile("NNN-NN-NNNN");
        assertTrue(ssn.matcher("SSN 123-45-6789 on file").find());
        assertFalse(ssn.matcher("9123-45-6789").find(), "never a part of a longer run");
        Pattern account = ShapeNotation.compile("N{4,17}");
        assertTrue(account.matcher("acct 00123456").find());
        assertFalse(account.matcher("acct 123").find());
        assertTrue(ShapeNotation.compile("AA-N{6,8}").matcher("MR-0012345").matches());
        for (String bad : List.of("", "N{0}", "N{3,2}", "N{41}", "N{1,2,3}", "N{", "(N)", "N*", "---", "N{a}")) {
            assertThrows(IllegalArgumentException.class, () -> ShapeNotation.compile(bad), bad);
        }
    }

    @Test
    void everyShippedShapeCompiles() {
        for (KindsList.Kind kind : KindsList.builtIn().kinds()) {
            kind.shapes().forEach(ShapeNotation::compile);
        }
    }

    private interface Change {
        void apply(Properties p);
    }

    private static void assertRefused(String what, Change change) throws IOException {
        Properties p = shipped();
        change.apply(p);
        assertThrows(IllegalStateException.class, () -> KindsList.read(p), what);
    }

    private static Properties shipped() throws IOException {
        Properties p = new Properties();
        try (var in = KindsList.class.getClassLoader().getResourceAsStream(KindsList.RESOURCE)) {
            p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        }
        return p;
    }

    private static RedactionCatalog.Entry entry(EntityType kind, String name, DetectionMethod detection,
                                                boolean on, boolean locked, boolean lastFour) {
        return new RedactionCatalog.Entry(kind, name, detection, FULL, on, locked, lastFour);
    }
}
