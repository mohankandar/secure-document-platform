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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0193 item 1 (final benchmark): on passports the vision model proposed each machine-readable line as a licence
 * number with a box over the whole line, to a person as CHARACTERS_UNSURE; accepted, it covered the passport number
 * (passport off) and the whole line (v6d-08, v6d-14; v6 and v6b too: 6 of the 8 cases vision CHARACTERS_UNSURE alone
 * sent to Review). The MRZ line is the MRZ reader's: its date of birth and number get their own characters' boxes.
 * Line places as OCR read v6d-08; the lines are ICAO's published specimen, not a person's.
 */
class Task0193VisionMrzLineTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    private static final AiModel VISION = new AiModel("vl:1", "vision-prompt-v4", "d".repeat(64));

    private static final String LINE_1 = "P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<";
    private static final String LINE_2 = "L898902C36UTO7408122F1204159ZE184226B<<<<<10";
    /** The model's boxes: one line, and both lines in one box (v6d-14). */
    private static final BoundingBox LINE_2_BOX = BoundingBox.of(0.109, 0.463, 0.632, 0.024);
    private static final BoundingBox BOTH_LINES = BoundingBox.of(0.110, 0.438, 0.631, 0.053);

    @Test
    void aLicenceTheModelReadsOnAnMrzLineIsDropped() {
        assertTrue(vision(passport(), Kind.GOVERNMENT_ID, LINE_2_BOX).isEmpty(), "never a whole-line person item");
        assertTrue(vision(passport(), Kind.GOVERNMENT_ID, BOTH_LINES).isEmpty());
    }

    @Test
    void anyOtherKindOnAnMrzLineIsDroppedToo() {
        assertTrue(vision(passport(), Kind.BANK_ACCOUNT, LINE_2_BOX).isEmpty());
        assertTrue(vision(passport(), Kind.SSN, LINE_2_BOX).isEmpty());
    }

    @Test
    void aLicenceOnItsOwnLabelledRowIsUnchanged() {
        PageText card = page(List.of(new Object[] {"DL", 0.10, 0.30, 0.02}, new Object[] {"D1234567", 0.15, 0.30, 0.06}));
        List<Candidate> found = vision(card, Kind.GOVERNMENT_ID, BoundingBox.of(0.15, 0.30, 0.06, 0.012));
        assertEquals(1, found.size());
        assertEquals(EntityType.DRIVERS_LICENSE_NUMBER, found.get(0).type());
        assertNull(found.get(0).placement().reason(), "covered under its own label");
    }

    @Test
    void wordsThatAreNoMrzLineStillGoTheirUsualWay() {
        // Fillers alone don't make an MRZ line: a short word with "<" in it is not one.
        assertEquals(false, VisionFindings.mrzLine("A<B 12345"));
        assertEquals(true, VisionFindings.mrzLine(LINE_2));
        assertEquals(true, VisionFindings.mrzLine(LINE_1 + " " + LINE_2));
        // As OCR read v6d-08's lines: most fillers read as letters, a stray mark.
        assertEquals(true, VisionFindings.mrzLine("P<UTOERIKSSONccANNAeMARIAcc<<ccccccccccc<cccc"));
        assertEquals(true, VisionFindings.mrzLine("L898902C36UTO7408122F1204159ZE184226B<<<§ce10"));
        // A sentence with fillers in it, or a long word without them, is no MRZ line.
        assertEquals(false, VisionFindings.mrzLine("Use <name> and <date> in the <field> template"));
        assertEquals(false, VisionFindings.mrzLine("Antidisestablishmentarianisms are long words"));
    }

    @Test
    void aLicenceOnALineAsOcrReadItIsDropped() {
        PageText noisy = page(List.of(
                new Object[] {"P<UTOERIKSSONccANNAeMARIAcc<<ccccccccccc<cccc", 0.1192, 0.4455, 0.6188},
                new Object[] {"L898902C36UTO7408122F1204159ZE184226B<<<§ce10", 0.1184, 0.4727, 0.6196}));
        assertTrue(vision(noisy, Kind.GOVERNMENT_ID, LINE_2_BOX).isEmpty());
        assertTrue(vision(noisy, Kind.GOVERNMENT_ID, BOTH_LINES).isEmpty());
    }

    private static PageText passport() {
        return page(List.of(new Object[] {LINE_1, 0.1192, 0.4455, 0.6188}, new Object[] {LINE_2, 0.1184, 0.4727, 0.6196}));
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

    private static List<Candidate> vision(PageText page, Kind kind, BoundingBox box) {
        return VisionFindings.of(VisionPageResult.read(1, VISION, List.of(new VisionPageResult.Item(kind, box)), false),
                policy(), page, false, TODAY);
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.BANK_ACCOUNT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER), 0.8, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now());
    }
}
