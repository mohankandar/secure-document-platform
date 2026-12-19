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
 * Task 0217 (A's 0216 trap): a card's security code left uncovered on a card-authorisation page. OCR reads nothing in its
 * boxed cell, so only the final check's own vision can hold it; since second-check-vision-v3 it asks for CVV. Made-up
 * values; a white page, so only the words and covers decide.
 */
class Task0217FinalCheckCvvTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));

    /** "Security Code" read, its boxed value not (as on the trap page); "Billing ZIP" further on the row. */
    private static PageText cardRow() {
        return new Page().word("Security", 0.10, 0.40, 0.06).word("Code", 0.17, 0.40, 0.04)
                .word("Billing", 0.40, 0.40, 0.05).word("ZIP", 0.46, 0.40, 0.03).build();
    }

    private static final BoundingBox VALUE = BoundingBox.of(0.24, 0.395, 0.04, 0.022);

    private static VisionPageResult.Item cvv(String text) {
        return new VisionPageResult.Item(Kind.CVV, VALUE, false, text, "Security Code");
    }

    @Test
    void aCvvTheModelReadsWhereOcrReadNothingIsHeld() {
        List<SecondCheck.Seen> seen = read(cardRow(), List.of(), answer(cvv("784")));
        assertEquals(1, seen.size());
        assertEquals("CVV", seen.get(0).code());
        assertEquals(EntityType.CVV, seen.get(0).type());
    }

    @Test
    void aCvvAlreadyUnderACoverIsNotHeldAgain() {
        // Task 0225 (c, design chat 13:08 option (1)): only a cover that carries the CVV's own characters lets the model's
        // re-report go. A cover without characters (a CVV only the vision model read has no text to read again) is not
        // trusted: the page is held (fail closed; was: not held).
        RedactionTarget place = RedactionTarget.of(1, 0.235, 0.39, 0.05, 0.03);
        assertTrue(read(cardRow(), List.of(place.covering(
                new com.securedoc.platform.application.port.out.PdfRedactionPort.CoveredCharacters("784"))),
                answer(cvv("784"))).isEmpty());
        assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)),
                read(cardRow(), List.of(place), answer(cvv("784"))));
    }

    @Test
    void aCvvItemWithUnreadOrOddCharactersStillGoesToAPerson() {
        for (String text : List.of("", "78", "78412")) {
            assertEquals(1, read(cardRow(), List.of(), answer(cvv(text))).size(), "characters '" + text + "'");
        }
    }

    @Test
    void aCvvOcrAlsoReadIsHeld() {
        PageText page = new Page().word("Security", 0.10, 0.40, 0.06).word("Code", 0.17, 0.40, 0.04)
                .word("784", 0.245, 0.40, 0.025).build();
        assertEquals(1, read(page, List.of(), answer(cvv("784"))).size());
    }

    @Test
    void theShapeIsThreeOrFourDigits() {
        assertTrue(SecondCheck.plausible(Kind.CVV, "784", ""));
        assertTrue(SecondCheck.plausible(Kind.CVV, "1234", ""));
        assertFalse(SecondCheck.plausible(Kind.CVV, "78", ""));
        assertFalse(SecondCheck.plausible(Kind.CVV, "78412", ""));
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
