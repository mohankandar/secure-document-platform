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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0212 (R7, design chat 14:57): the model's date-of-birth item without characters, boxed one row below its own label
 * "3 DOB" (v6b-04, v6b-27, v6b-30 at BEFORE_KEEPING: the box on the next row's unread field number, no word in it).
 */
class Task0212LabelOneRowOffTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));


    /** The label rows and the name row as OCR read v6b-04's finished page (values left out). */
    private static Page idCard() {
        return new Page().word("4d", 0.353, 0.173, 0.016).word("DLN", 0.374, 0.173, 0.027)
                .word("3", 0.353, 0.196, 0.008, 0.55).word("DOB", 0.365, 0.196, 0.030, 0.55);
    }

    private static final List<RedactionTarget> COVERS = List.of(RedactionTarget.of(1, 0.429, 0.164, 0.128, 0.025),
            RedactionTarget.of(1, 0.429, 0.185, 0.128, 0.025));
    private static final List<BoundingBox> COVER_BOXES = List.of(BoundingBox.of(0.429, 0.164, 0.128, 0.025),
            BoundingBox.of(0.429, 0.185, 0.128, 0.025));
    private static final BoundingBox ONE_ROW_BELOW = BoundingBox.of(0.347, 0.213, 0.09, 0.019);

    private static VisionPageResult.Item dob(BoundingBox box, String label) {
        return new VisionPageResult.Item(Kind.DATE_OF_BIRTH, box, false, null, label);
    }

    @Test
    void theBoxOneRowBelowItsOwnLabelBesideTheCoverIsThatLabel() {
        PageText page = idCard().word("FERREIRA", 0.441, 0.217, 0.106).word("PRIYAK", 0.441, 0.239, 0.079).build();
        assertTrue(read(page, COVERS, answer(dob(ONE_ROW_BELOW, "3 DOB"))).isEmpty());
        assertTrue(read(page, COVERS, answer(dob(ONE_ROW_BELOW, "DOB"))).isEmpty());
    }

    @Test
    void withoutTheCoverBesideTheLabelItIsStillHeld() {
        PageText page = idCard().word("FERREIRA", 0.441, 0.217, 0.106).build();
        assertEquals(1, read(page, List.of(), answer(dob(ONE_ROW_BELOW, "3 DOB"))).size());
    }

    @Test
    void aWordWithADigitInTheBoxIsStillHeld() {
        // A readable date in the box: R7 must not clear it (the box check then holds it).
        PageText date = idCard().word("07/12/1984", 0.350, 0.217, 0.080).build();
        assertEquals(1, read(date, COVERS, answer(dob(ONE_ROW_BELOW, "3 DOB"))).size());
        // The next row's field number read: R7 says no (a later rule may still drop a lone "1").
        PageText number = idCard().word("1", 0.350, 0.217, 0.006).word("FERREIRA", 0.441, 0.217, 0.106).build();
        assertFalse(OcrLabelBinding.labelOneRowOff(number, EntityType.DATE_OF_BIRTH, ONE_ROW_BELOW, "3 DOB",
                COVER_BOXES));
        PageText none = idCard().word("FERREIRA", 0.441, 0.217, 0.106).build();
        assertTrue(OcrLabelBinding.labelOneRowOff(none, EntityType.DATE_OF_BIRTH, ONE_ROW_BELOW, "3 DOB",
                COVER_BOXES));
    }

    @Test
    void theModelNamingNoLabelOrAnotherOneIsStillHeld() {
        PageText page = idCard().word("FERREIRA", 0.441, 0.217, 0.106).build();
        assertEquals(1, read(page, COVERS, answer(dob(ONE_ROW_BELOW, null))).size());
        assertEquals(1, read(page, COVERS, answer(dob(ONE_ROW_BELOW, "1 NAME"))).size());
    }

    @Test
    void aBoxNotLeftAlignedWithTheLabelOrTwoRowsOffIsStillHeld() {
        PageText page = idCard().word("FERREIRA", 0.441, 0.217, 0.106).build();
        assertEquals(1, read(page, COVERS, answer(dob(BoundingBox.of(0.300, 0.213, 0.09, 0.019), "3 DOB"))).size(),
                "the label starts right of the box's left half");
        assertEquals(1, read(page, COVERS, answer(dob(BoundingBox.of(0.347, 0.245, 0.09, 0.019), "3 DOB"))).size(),
                "two rows below");
    }

    @Test
    void aReadableDigitOnTheBoxsRowUpToTheCoversEndIsStillHeld() {
        PageText page = idCard().word("1984", 0.470, 0.217, 0.040).build();
        assertEquals(1, read(page, COVERS, answer(dob(ONE_ROW_BELOW, "3 DOB"))).size());
    }

    @Test
    void aLabelThatFailsR2IsStillHeld() {
        // A readable digit on the label's own row, past the cover and before any next label.
        PageText page = idCard().word("1990", 0.565, 0.196, 0.030).word("FERREIRA", 0.441, 0.217, 0.106).build();
        assertEquals(1, read(page, COVERS, answer(dob(ONE_ROW_BELOW, "3 DOB"))).size());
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
