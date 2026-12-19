package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.service.OcrLabelBinding;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0260 (P3, design chat 6 Dec 04:42; v6e-05's upgrade page, B's evening round): the final check's model reports a
 * covered SSN's last four as "XXXX", its box over the label "Social Security No. on file, last 4 digits:" and the cover.
 * (a) characters with no digit are none for R2 and R7; (b) the label's phrase ("No.", "on file", "last 4 digits") holds
 * no value. Both ways: a readable digit on the row, a digit that is not the count, or no cover: still held. Made-up
 * layout, white page, so only the words decide.
 */
class Task0260PlaceholderOwnLabelTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));
    private static final double ROW = 0.268;
    private static final String LABEL = "Social Security No. on file, last 4 digits:";
    /** The model's box: the label and the cover after it. */
    private static final BoundingBox BOX = BoundingBox.of(0.084, 0.265, 0.348, 0.018);
    private static final RedactionTarget COVER = RedactionTarget.of(1, 0.345, 0.265, 0.080, 0.018);
    private static final BoundingBox COVER_BOX = BoundingBox.of(0.345, 0.265, 0.080, 0.018);

    /** The row as read: the label, then OCR's unsure reading of the cover (what made the item unsure), then the next sentence. */
    private static Page labelRow() {
        return new Page().word("Social", 0.086, ROW, 0.043).word("Security", 0.129, ROW, 0.057)
                .word("No.", 0.183, ROW, 0.029).word("on", 0.209, ROW, 0.021).word("file,", 0.230, ROW, 0.029)
                .word("last", 0.256, ROW, 0.029).word("4", 0.281, ROW, 0.016).word("digits:", 0.294, ROW, 0.044)
                .word("TN.", 0.371, ROW, 0.079, 0.23);
    }

    private static Page withNextSentence(Page page) {
        return page.word("No", 0.429, ROW, 0.025).word("other", 0.451, ROW, 0.042)
                .word("identifiers", 0.490, ROW, 0.072);
    }

    private static VisionPageResult.Item ssn(String characters) {
        return new VisionPageResult.Item(Kind.SSN, BOX, false, characters, LABEL);
    }

    @Test
    void theLastFourReportedAsXxxxOnItsOwnLabelBesideTheCoverIsThatCoveredValue() {
        // Red before 0260: "XXXX" is characters (R2 not tried) and "No.", "on", "file", "last", "4", "digits" are other
        // words: CHARACTERS_UNSURE.
        PageText page = withNextSentence(labelRow()).build();
        assertTrue(read(page, List.of(COVER), ssn("XXXX")).isEmpty());
        assertTrue(read(page, List.of(COVER), ssn("redacted")).isEmpty());
    }

    @Test
    void theLabelsPhraseIsNoValueForR2() {
        // Red before 0260 (b): OTHER_WORD.
        PageText page = withNextSentence(labelRow()).build();
        assertNull(OcrLabelBinding.whyNotBesideACover(page, EntityType.SSN, BOX, List.of(COVER_BOX)));
        PageText glued = new Page().word("Social", 0.086, ROW, 0.043).word("Security", 0.129, ROW, 0.057)
                .word("No.", 0.183, ROW, 0.029).word("last4", 0.256, ROW, 0.040).word("digits:", 0.300, ROW, 0.040)
                .build();
        assertNull(OcrLabelBinding.whyNotBesideACover(glued, EntityType.SSN, BOX, List.of(COVER_BOX)),
                "OCR's \"last4\" is the phrase too");
    }

    @Test
    void aReadableDigitOnTheRowAfterTheCoverIsStillHeld() {
        PageText page = labelRow().word("7731", 0.440, ROW, 0.030).build();
        assertEquals(1, read(page, List.of(COVER), ssn("XXXX")).size());
    }

    @Test
    void aDigitInTheBoxThatIsNotTheLastFoursCountIsStillHeld() {
        PageText page = new Page().word("Social", 0.086, ROW, 0.043).word("Security", 0.129, ROW, 0.057)
                .word("No.", 0.183, ROW, 0.029).word("12", 0.215, ROW, 0.016).word("TN.", 0.371, ROW, 0.079, 0.23)
                .build();
        assertEquals("OTHER_WORD", OcrLabelBinding.whyNotBesideACover(page, EntityType.SSN, BOX, List.of(COVER_BOX)));
        assertEquals(1, read(page, List.of(COVER), ssn("XXXX")).size());
    }

    @Test
    void charactersWithADigitAreStillAValueAndHeld() {
        PageText page = withNextSentence(labelRow()).build();
        assertEquals(1, read(page, List.of(COVER), ssn("XXX-XX-7731")).size());
    }

    @Test
    void withoutACoverBesideTheLabelItIsStillHeld() {
        PageText page = withNextSentence(labelRow()).build();
        assertEquals(1, read(page, List.of(), ssn("XXXX")).size());
    }

    @Test
    void anotherWordInTheBoxIsNoLabelForR2() {
        PageText page = new Page().word("Social", 0.086, ROW, 0.043).word("Security", 0.129, ROW, 0.057)
                .word("Trevor", 0.190, ROW, 0.040).word("TN.", 0.371, ROW, 0.079, 0.23).build();
        // R2 says no; what happens next is the rules after it, unchanged by 0260.
        assertEquals("OTHER_WORD", OcrLabelBinding.whyNotBesideACover(page, EntityType.SSN, BOX, List.of(COVER_BOX)));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static List<SecondCheck.Seen> read(PageText words, List<RedactionTarget> covers, VisionPageResult.Item item) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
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
