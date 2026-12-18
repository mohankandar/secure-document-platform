package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vision.VisionPageResult.Kind;
import com.securedoc.platform.application.detection.service.OcrLabelBinding;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0205 (from 0201's BEFORE_KEEPING replays; design chat 09:36): R1 what OCR reads on a cover or a speck is no
 * readable digit; R2 a box on its own label beside a covered value is that label; R4 an account masked by its sender to
 * its last four is no hold; R6 with a looped answer the page check is enough for a box with no characters and no value.
 * Each both ways: a readable value of the kind is still held. Made-up values; a white page, so only the words decide.
 */
class Task0205FinalCheckTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));

    // ----------------------------------------------------------------------------------- R1: the W-2 SSN row

    private static final BoundingBox SSN_ROW = BoundingBox.of(0.087, 0.155, 0.513, 0.021);
    private static final RedactionTarget SSN_COVER = RedactionTarget.of(1, 0.30, 0.155, 0.20, 0.021);

    private static Page ssnRow() {
        return new Page().word("a", 0.090, 0.158, 0.008).word("Employee's", 0.100, 0.158, 0.07)
                .word("social", 0.175, 0.158, 0.04).word("security", 0.218, 0.158, 0.055)
                .word("number", 0.276, 0.158, 0.02);
    }

    @Test
    void r1WhatOcrReadsOnTheCoverAndASpeckAreNoReadableDigit() {
        // v6b-12: the black bar read as a garbled word with digits (confidence 0) and a 1-pixel "9.".
        PageText page = ssnRow().word("Ee8Z1", 0.320, 0.158, 0.10, 0.0).word("9.", 0.505, 0.160, 0.001, 0.0).build();
        assertTrue(read(page, List.of(SSN_COVER), answer(new VisionPageResult.Item(Kind.SSN, SSN_ROW))).isEmpty());
    }

    @Test
    void r1ARealDigitBesideTheCoverIsStillHeld() {
        PageText page = ssnRow().word("Ee8Z1", 0.320, 0.158, 0.10, 0.0).word("4821", 0.520, 0.158, 0.03, 0.9).build();
        assertEquals(1, read(page, List.of(SSN_COVER), answer(new VisionPageResult.Item(Kind.SSN, SSN_ROW))).size());
    }

    // ------------------------------------------------------------------------------- R2: a photo ID's DOB label

    private static final BoundingBox DOB_LABEL = BoundingBox.of(0.345, 0.195, 0.075, 0.022);
    private static final RedactionTarget DOB_COVER = RedactionTarget.of(1, 0.43, 0.196, 0.126, 0.020);

    /** v6d-15: OCR reads the field number glued to its name. */
    private static Page dobRow() {
        return new Page().word("3DOB", 0.350, 0.200, 0.03, 0.45);
    }

    @Test
    void r2AlsoWithTheFieldNumberAndLabelReadApart() {
        PageText page = new Page().word("4d", 0.347, 0.200, 0.012).word("DLN", 0.362, 0.200, 0.0225).build();
        assertTrue(read(page, List.of(DOB_COVER), answer(new VisionPageResult.Item(Kind.GOVERNMENT_ID, DOB_LABEL)))
                .isEmpty());
    }

    @Test
    void r2AnItemWithoutCharactersOnItsLabelBesideTheCoverIsThatLabel() {
        PageText page = dobRow().word("15", 0.600, 0.200, 0.015).word("SEX", 0.618, 0.200, 0.022).build();
        assertTrue(read(page, List.of(DOB_COVER), answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, DOB_LABEL)))
                .isEmpty());
    }

    @Test
    void r2TheLabelJustBelowTheModelsBoxIsReadAsTheBoxCheckReadsIt() {
        // v6d-15 at BEFORE_KEEPING: "3" and "DOB" (read unsurely) centre just below the model's box; the box check reads
        // them with its margin, so R2 does too.
        BoundingBox box = BoundingBox.of(0.347, 0.183, 0.073, 0.016);
        PageText page = new Page().word("3", 0.353, 0.1935, 0.008, 0.55).word("DOB", 0.365, 0.1935, 0.03, 0.55)
                .word("15", 0.600, 0.1935, 0.015).word("SEX", 0.618, 0.1935, 0.022).build();
        RedactionTarget cover = RedactionTarget.of(1, 0.44, 0.190, 0.12, 0.016);
        assertTrue(read(page, List.of(cover), answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, box))).isEmpty());
        assertEquals(1, read(page, List.of(), answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, box))).size(),
                "without the cover: held as today");
    }

    @Test
    void task0210TheFieldNumberCountsInReadingOrderEvenWhereItsNameSitsAHairHigher() {
        // v6b-06 at BEFORE_KEEPING: "DLN" centres 0.001 above "4d"; ordered by height alone the number came after it.
        BoundingBox box = BoundingBox.of(0.333, 0.168, 0.079, 0.019);
        List<BoundingBox> covers = List.of(BoundingBox.of(0.419, 0.163, 0.118, 0.028));
        PageText page = new Page().word("4d", 0.339, 0.1770, 0.016).word("DLN", 0.360, 0.1760, 0.028).build();
        assertNull(OcrLabelBinding.whyNotBesideACover(page, EntityType.DRIVERS_LICENSE_NUMBER, box, covers));
        PageText after = new Page().word("DLN", 0.339, 0.1760, 0.028).word("4d", 0.372, 0.1770, 0.016).build();
        assertEquals("OTHER_WORD", OcrLabelBinding.whyNotBesideACover(after, EntityType.DRIVERS_LICENSE_NUMBER, box,
                covers), "a number after the name in reading order is another word: held");
        assertEquals("NO_COVER_BESIDE", OcrLabelBinding.whyNotBesideACover(page, EntityType.DRIVERS_LICENSE_NUMBER, box,
                List.of()));
    }

    @Test
    void task0210AGluedLabelReadWithADigitForItsLetterIsStillItsLabel() {
        // v6d-19: OCR read "3DOB" as "3D0B"; "d0b" is a reading of "DOB" the label table knows.
        PageText page = new Page().word("3D0B", 0.350, 0.200, 0.03, 0.45).word("15", 0.600, 0.200, 0.015)
                .word("SEX", 0.618, 0.200, 0.022).build();
        assertTrue(read(page, List.of(DOB_COVER), answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, DOB_LABEL)))
                .isEmpty());
        PageText other = new Page().word("3D0X", 0.350, 0.200, 0.03, 0.45).build();
        assertEquals(1, read(other, List.of(DOB_COVER), answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH,
                DOB_LABEL))).size(), "another word: held");
    }

    @Test
    void r2AReadableDigitOnTheRowBeforeTheNextLabelIsStillHeld() {
        PageText page = dobRow().word("1990", 0.565, 0.200, 0.03).build();
        assertEquals(1, read(page, List.of(DOB_COVER),
                answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, DOB_LABEL))).size());
    }

    @Test
    void r2WithoutACoverBesideItIsStillHeld() {
        PageText page = dobRow().build();
        assertEquals(1, read(page, List.of(), answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, DOB_LABEL))).size());
    }

    @Test
    void r2AnotherWordInTheBoxIsStillHeld() {
        PageText page = dobRow().word("07", 0.400, 0.200, 0.012).build();
        assertEquals(1, read(page, List.of(DOB_COVER),
                answer(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, DOB_LABEL))).size());
    }

    // --------------------------------------------------------------------- R4: the paystub's masked account

    private static final BoundingBox ACCOUNT = BoundingBox.of(0.217, 0.327, 0.096, 0.020);

    private static VisionPageResult.Item account(String characters) {
        return new VisionPageResult.Item(Kind.BANK_ACCOUNT, ACCOUNT, false, characters, "Direct deposit: Checking");
    }

    private static Page depositRow() {
        return new Page().word("Direct", 0.080, 0.330, 0.04).word("deposit:", 0.123, 0.330, 0.05)
                .word("Checking", 0.150, 0.330, 0.06);
    }

    @Test
    void r4AnAccountMaskedToItsLastFourIsNoHold() {
        // v6-26: OCR reads the mask signs as letters glued to the four digits.
        PageText page = depositRow().word("This\"4417.", 0.222, 0.330, 0.07).build();
        assertTrue(read(page, List.of(), answer(account("*****4417"))).isEmpty());
    }

    @Test
    void r4MoreDigitsOnThePageThanTheLastFourAreStillHeld() {
        PageText page = depositRow().word("883104417", 0.222, 0.330, 0.07).build();
        assertEquals(1, read(page, List.of(), answer(account("*****4417"))).size());
    }

    @Test
    void r4NeverForAnSsnOrItin() {
        PageText page = new Page().word("XXX-XX-4417", 0.222, 0.330, 0.07).build();
        VisionPageResult.Item ssn = new VisionPageResult.Item(Kind.SSN, ACCOUNT, false, "*****4417", "SSN");
        assertFalse(SecondCheck.maskedAccountLastFour(EntityType.SSN, ssn, page));
        assertFalse(SecondCheck.maskedAccountLastFour(EntityType.ITIN, ssn, page));
        assertTrue(SecondCheck.maskedAccountLastFour(EntityType.BANK_ACCOUNT_NUMBER, ssn, page),
                "the same characters under the account kind");
    }

    // ------------------------------------------------------------------------ R6: a looped answer, v6-06

    private static final BoundingBox PHONE_ROW = BoundingBox.of(0.60, 0.256, 0.187, 0.017);

    /** v6-06 (a skewed photo): the phone read with a mark glued in. */
    private static PageText phoneRow() {
        return new Page().word("#", 0.602, 0.258, 0.005, 0.5).word("555-014%(407)", 0.610, 0.258, 0.09, 0.5).build();
    }

    @Test
    void r6WithALoopedAnswerABoxWithoutCharactersOrValueIsOnlyThePageCheck() {
        PageText page = phoneRow();
        List<SecondCheck.Seen> seen = read(page, List.of(), looped(new VisionPageResult.Item(
                Kind.CREDIT_CARD_NUMBER, PHONE_ROW)));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(null, seen.get(0).type(), "the page check");
    }

    @Test
    void r6AValidValueOfTheKindInTheBoxIsStillHeldWithTheLoop() {
        PageText page = new Page().word("Card", 0.520, 0.258, 0.03).word("number", 0.552, 0.258, 0.045)
                .word("4111", 0.605, 0.258, 0.03).word("1111", 0.638, 0.258, 0.03).word("1111", 0.671, 0.258, 0.03)
                .word("1111", 0.704, 0.258, 0.03).build();
        List<SecondCheck.Seen> seen = read(page, List.of(), looped(new VisionPageResult.Item(
                Kind.CREDIT_CARD_NUMBER, PHONE_ROW)));
        assertTrue(seen.stream().anyMatch(s -> s.type() == EntityType.CREDIT_CARD_NUMBER), seen.toString());
    }

    @Test
    void r6WithALoopedAnswerABoxOnBlankSpaceIsOnlyThePageCheck() {
        List<SecondCheck.Seen> seen = read(phoneRow(), List.of(), looped(new VisionPageResult.Item(
                Kind.CREDIT_CARD_NUMBER, BoundingBox.of(0.60, 0.296, 0.187, 0.021))));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(null, seen.get(0).type(), "the page check");
    }

    @Test
    void r6WithoutALoopTheBoxIsHeldAsToday() {
        PageText page = phoneRow();
        List<SecondCheck.Seen> seen = read(page, List.of(), answer(new VisionPageResult.Item(
                Kind.CREDIT_CARD_NUMBER, PHONE_ROW)));
        assertTrue(seen.stream().anyMatch(s -> s.type() == EntityType.CREDIT_CARD_NUMBER), seen.toString());
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static VisionPageResult answer(VisionPageResult.Item item) {
        return VisionPageResult.read(1, MODEL, List.of(item), false);
    }

    private static VisionPageResult looped(VisionPageResult.Item item) {
        return VisionPageResult.readInPart(1, MODEL, List.of(item));
    }

    private static List<SecondCheck.Seen> read(PageText words, List<RedactionTarget> covers, VisionPageResult answer) {
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(white(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                covers, List.of(), new LinkedHashSet<>(), Set.of());
    }

    private static byte[] white() {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 200, 200);
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH,
                EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ACCOUNT_NUMBER, EntityType.DRIVERS_LICENSE_NUMBER), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(true, 0.85));
    }

    /** A read page built word by word: text, left, top, width (height 0.012), confidence. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double width) {
            return word(word, left, top, width, 0.9);
        }

        Page word(String word, double left, double top, double width, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, 0.012, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
