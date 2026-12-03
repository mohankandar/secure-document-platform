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
}
