package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.detection.service.MicrLine;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0178 (E2): the MICR line is the label of the routing and account numbers; the check number is no finding. The
 * lines are the v6d voided checks as Tesseract reads them (synthetic test data).
 */
class Task0178MicrLineTest {

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "| :231734776|: 163477225893]|' 3153;231734776;163477225893;3153",
            "| :221085286|: 613142051||' 1109;221085286;613142051;1109",
            "|:297224291|: 8090258124485] | ';297224291;8090258124485;",
            "|:235049690|: 882981627324||' 1886;235049690;882981627324;1886",
            "|:316489027|: 653016927495||' 1974;316489027;653016927495;1974"})
    void theRoutingAndAccountAreLabelledByTheLineAndTheCheckNumberStays(String line, String routing, String account,
                                                                         String checkNumber) {
        String page = "Voided check for direct debit set-up\nPAY TO THE ORDER OF\nPinnacle Savings Bank\nMEMO\n" + line;
        List<DetectedEntity> found = new ArrayList<>();
        new OptInPatternDetector().detectCheckLinesOnly(page, 1, found);
        assertEquals(2, found.size(), found.toString());
        DetectedEntity r = found.get(0);
        DetectedEntity a = found.get(1);
        assertEquals("BANK_ROUTING_NUMBER", r.entityType());
        assertEquals(routing, page.substring(r.startOffset(), r.endOffset()));
        assertEquals("BANK_ACCOUNT_NUMBER", a.entityType());
        assertEquals(account, page.substring(a.startOffset(), a.endOffset()));
        for (DetectedEntity e : found) {
            assertEquals(MicrLine.LABEL_WORDS, e.labelWords(), "the MICR line is the label");
            assertNull(e.reasonCode(), "covered, nothing for a person");
        }
        if (checkNumber != null) {
            int at = page.lastIndexOf(checkNumber);
            assertTrue(found.stream().noneMatch(e -> e.startOffset() < at + 4 && at < e.endOffset()),
                    "the check number stays visible");
        }
    }

    /**
     * Task 0237: the line as it reads once its two reading-service pieces are one row again (v6e-26's check; digits made
     * up): the left bar read as "I" between the routing number and the account number takes nothing away.
     */
    @org.junit.jupiter.api.Test
    void theAccountAfterTheRoutingNumberIsFoundWithTheLeftBarReadAsALetter() {
        String page = "Voided check for direct debit set-up\nPAY TO THE ORDER OF\nPinnacle Savings Bank\nMEMO\n"
                + ": : 231734776]: I 1634772258931 1128";
        List<DetectedEntity> found = new ArrayList<>();
        new OptInPatternDetector().detectCheckLinesOnly(page, 1, found);
        assertEquals(2, found.size(), found.toString());
        assertEquals("231734776", page.substring(found.get(0).startOffset(), found.get(0).endOffset()));
        assertEquals("BANK_ACCOUNT_NUMBER", found.get(1).entityType());
        assertEquals("1634772258931", page.substring(found.get(1).startOffset(), found.get(1).endOffset()));
    }

    /**
     * Task 0237: the reading service read the bar of the closing transit symbol as a "1" joined to the routing number
     * (v6d-28's and v6e-12's checks; digits made up). Ten digits, the first nine a valid routing number, the tenth a
     * "1" right before the symbol's colon: the routing number and that bar are covered together, and the account follows.
     */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            ":2317347761: 16347722589311' 1128;2317347761;16347722589311",
            ":2210852861: 613142051288 1109;2210852861;613142051288"})
    void aTransitBarReadAsATrailingOneIsCoveredWithTheRoutingNumber(String line, String covered, String account) {
        String page = "Voided check for direct debit set-up\nPAY TO THE ORDER OF\nPinnacle Savings Bank\nMEMO\n" + line;
        List<DetectedEntity> found = new ArrayList<>();
        new OptInPatternDetector().detectCheckLinesOnly(page, 1, found);
        assertEquals(2, found.size(), found.toString());
        assertEquals("BANK_ROUTING_NUMBER", found.get(0).entityType());
        assertEquals(covered, page.substring(found.get(0).startOffset(), found.get(0).endOffset()));
        assertEquals("BANK_ACCOUNT_NUMBER", found.get(1).entityType());
        assertEquals(account, page.substring(found.get(1).startOffset(), found.get(1).endOffset()));
        for (DetectedEntity e : found) {
            assertEquals(MicrLine.LABEL_WORDS, e.labelWords(), "the MICR line is the label");
            assertNull(e.reasonCode(), "covered, nothing for a person");
        }
    }

    /**
     * Task 0237, the other way: ten digits are a routing number only with the bar's "1" last and the symbol right after
     * it, and only when the first nine pass the check digit.
     */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            ":2317347765: 16347722589311' 1128",
            ":2317347761 16347722589311' 1128",
            ":2317347751: 16347722589311' 1128"})
    void tenDigitsAreNoRoutingNumberOtherwise(String line) {
        String page = "Voided check for direct debit set-up\nPAY TO THE ORDER OF\nPinnacle Savings Bank\nMEMO\n" + line;
        List<DetectedEntity> found = new ArrayList<>();
        new OptInPatternDetector().detectCheckLinesOnly(page, 1, found);
        assertTrue(found.stream().noneMatch(e -> "BANK_ROUTING_NUMBER".equals(e.entityType())), found.toString());
    }
}
