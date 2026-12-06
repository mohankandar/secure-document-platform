package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0235 (4) (owner 5 Dec 23:16; B's overnight benchmark, v6e-30 p1): the check-line reader took a passport's second
 * machine-readable line for a cheque's line and gave two items on it, a routing and an account number, each boxed over
 * part of the line; OCR reads the line as one long word whose centre is outside both boxes, so the boxes held "no words"
 * and went to a person as CHARACTERS_UNSURE, and were confirmed (the passport number, kind off, covered). An MRZ line is
 * never a cheque's line. Lines are ICAO's published specimen, places as on the v6e-30 page.
 */
class Task0235MrzNotACheckLineTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v5", "d".repeat(64));

    private static final String LINE_1 = "P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<";
    private static final String LINE_2 = "L898902C36UTO7408122F1204159ZE184226B<<<<<10";
    /** The check-line reader's two boxes on line 2 (v6e-30: left 0.111 and 0.252). */
    private static final BoundingBox ROUTING_BOX = BoundingBox.of(0.111, 0.465, 0.141, 0.024);
    private static final BoundingBox ACCOUNT_BOX = BoundingBox.of(0.252, 0.465, 0.127, 0.024);

    @Test
    void checkLineItemsOnPartOfAnMrzLineAreDropped() {
        assertTrue(checkLine(passport(), Kind.ROUTING_NUMBER, ROUTING_BOX).isEmpty());
        assertTrue(checkLine(passport(), Kind.BANK_ACCOUNT, ACCOUNT_BOX).isEmpty());
    }

    @Test
    void asOcrReadsTheLineTooWithFillersReadAsLetters() {
        PageText noisy = page(List.of(
                new Object[] {"P<UTOERIKSSONccANNAeMARIAcc<<ccccccccccc<cccc", 0.1192, 0.4455, 0.6188},
                new Object[] {"L898902C36UTO7408122F1204159ZE184226B<<<§ce10", 0.1184, 0.4727, 0.6196}));
        assertTrue(checkLine(noisy, Kind.ROUTING_NUMBER, ROUTING_BOX).isEmpty());
        assertTrue(checkLine(noisy, Kind.BANK_ACCOUNT, ACCOUNT_BOX).isEmpty());
    }

    @Test
    void aChequesOwnLineIsStillACheckLine() {
        // A cheque's MICR line: transit marks and numbers, no fillers. Its items stay (covered or a person, never dropped).
        PageText cheque = page(List.of(
                new Object[] {"Pay", 0.10, 0.30, 0.03}, new Object[] {"to", 0.14, 0.30, 0.02},
                new Object[] {"⑆021000021⑆", 0.111, 0.4727, 0.14}, new Object[] {"123456789⑈", 0.26, 0.4727, 0.12},
                new Object[] {"1001", 0.40, 0.4727, 0.05}));
        assertEquals(1, checkLine(cheque, Kind.ROUTING_NUMBER, ROUTING_BOX).size());
        assertEquals(1, checkLine(cheque, Kind.BANK_ACCOUNT, BoundingBox.of(0.255, 0.465, 0.13, 0.024)).size());
    }

    @Test
    void theRowIsReadWholeWhateverPartTheBoxHolds() {
        assertEquals(LINE_2, OcrLabelBinding.rowThrough(passport(), ACCOUNT_BOX));
        assertEquals("", OcrLabelBinding.rowThrough(passport(), BoundingBox.of(0.111, 0.90, 0.1, 0.02)));
    }

    private static PageText passport() {
        return page(List.of(new Object[] {"Passport", 0.35, 0.17, 0.08}, new Object[] {"No.", 0.44, 0.17, 0.03},
                new Object[] {LINE_1, 0.1192, 0.4455, 0.6188}, new Object[] {LINE_2, 0.1184, 0.4727, 0.6196}));
    }

    private static PageText page(List<Object[]> words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double top = -1;
        for (Object[] w : words) {
            double wordTop = (double) w[2];
            if (!text.isEmpty()) text.append(wordTop == top ? " " : "\n");
            top = wordTop;
            int start = text.length();
            text.append((String) w[0]);
            spans.add(new TextSpan(start, text.length(), (double) w[1], wordTop, (double) w[3], 0.012, 0.95));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.9);
    }

    private static List<Candidate> checkLine(PageText page, Kind kind, BoundingBox box) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(kind, box, true)),
                false), policy(), page, false, TODAY);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.BANK_ACCOUNT_NUMBER, EntityType.BANK_ROUTING_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER), 0.8,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }
}
