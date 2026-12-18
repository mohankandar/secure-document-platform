package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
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
import com.securedoc.platform.domain.finding.FindingPlacement;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0196: the final check's own vision reading gets detection's protections. A box beside the model's own
 * characters on the finished page is moved onto them (a readable value is held where it is); a page whose answer
 * looped is one page check, not a hold per repeated box; a box on blank space is still held (never weaker). Made-up
 * values.
 */
class Task0196FinalCheckVisionTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));

    private boolean covered;

    @Test
    void aReadableScoreBesideTheModelsBoxIsHeldWhereItIs() {
        // The model boxed the label "Credit Score"; its characters "655" stand right of it, readable.
        BoundingBox box = BoundingBox.of(0.100, 0.295, 0.10, 0.022);
        List<SecondCheck.Seen> seen = read(score(), VisionPageResult.read(1, MODEL, List.of(
                new VisionPageResult.Item(Kind.CREDIT_SCORE, box, false, "655", "Credit Score")), false));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.CREDIT_SCORE, seen.get(0).type());
        assertTrue(seen.get(0).box().left() > 0.20, "held at the value: " + seen.get(0).box());
        assertEquals(FindingPlacement.LEFT_READABLE, seen.get(0).reason(), "its own label and a valid shape: readable");
    }

    @Test
    void aCoveredValueIsNoHitAndTheBoxIsNotMovedOntoOtherWords() {
        // The value is covered: OCR reads no "655" on the finished page, so the box stays on the black cover.
        covered = true;
        PageText page = new Page().word("Credit", 0.100, 0.300, 0.9).word("Score", 0.150, 0.300, 0.9).build();
        BoundingBox onCover = BoundingBox.of(0.215, 0.295, 0.04, 0.022);
        assertTrue(read(page, VisionPageResult.read(1, MODEL, List.of(
                new VisionPageResult.Item(Kind.CREDIT_SCORE, onCover, false, "655", "Credit Score")), false)).isEmpty());
    }

    @Test
    void aPageWhoseAnswerLoopedIsOnePageCheck() {
        // The adapter makes a marching answer one item and the page read in part (VisionModelAdapterTest).
        BoundingBox blank = BoundingBox.of(0.588, 0.600, 0.05, 0.015);
        List<SecondCheck.Seen> seen = read(score(), VisionPageResult.readInPart(1, MODEL, List.of(
                new VisionPageResult.Item(Kind.CREDIT_SCORE, blank, false, "655", "Credit Score"))));
        assertEquals(1, seen.stream().filter(s -> s.type() == null).count(), "one page check: " + seen);
        assertTrue(seen.size() <= 2, "not a hold per repeated box: " + seen);
    }

    @Test
    void aBoxOnBlankSpaceWithoutCharactersIsStillHeld() {
        // Never weaker: OCR may miss a handwritten value the model sees; no words there is still a person's call.
        BoundingBox blank = BoundingBox.of(0.588, 0.600, 0.05, 0.015);
        List<SecondCheck.Seen> seen = read(score(), VisionPageResult.read(1, MODEL, List.of(
                new VisionPageResult.Item(Kind.CREDIT_SCORE, blank)), false));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals("CHARACTERS_UNSURE", seen.get(0).reason());
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private static PageText score() {
        return new Page().word("Credit", 0.100, 0.300, 0.9).word("Score", 0.150, 0.300, 0.9)
                .word("655", 0.215, 0.300, 0.9).build();
    }

    private List<SecondCheck.Seen> read(PageText words, VisionPageResult answer) {
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                List.of(), List.of(), new LinkedHashSet<>(), Set.of());
    }

    /** A white page; with the value covered, a black box over "655". */
    private byte[] png() {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 200, 200);
        if (covered) {
            g.setColor(Color.BLACK);
            g.fillRect(42, 58, 12, 7);
        }
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.CREDIT_SCORE), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(true, 0.85));
    }

    /** A read page built word by word: text, left, top, confidence. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, 0.0075 * word.length(), 0.012, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
