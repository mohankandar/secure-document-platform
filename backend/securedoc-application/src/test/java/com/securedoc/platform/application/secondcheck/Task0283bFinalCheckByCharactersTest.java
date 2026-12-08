package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.CoveredCharacters;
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
import org.junit.jupiter.api.DisplayName;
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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0283b (P1, owner 8 Dec 08:24), the final check: under {@code placement=characters} an item with characters that
 * stand nowhere on the finished page's words is let go only when they equal the characters of a value covered on this
 * page, of its kind or one standing in for it; everything else is held. A readable copy is held as today. Items without
 * characters keep the box rules. Each case in both positions. Made-up values.
 */
class Task0283bFinalCheckByCharactersTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-gemma-v1", "d".repeat(64));
    private static final SecondCheck.Seen HELD = SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED);
    /** The model's box, off its value on blank space (as Gemma 4 boxes about 1 in 5 values). */
    private static final BoundingBox OFF = BoundingBox.of(0.600, 0.600, 0.05, 0.02);
    /** The SSN's place on its row, covered: no word there. */
    private static final BoundingBox SSN_PLACE = BoundingBox.of(0.212, 0.296, 0.03, 0.02);

    private static PageText coveredSsnPage() {
        return new Page().word("Employee", 0.100, 0.300, 0.9).word("SSN", 0.150, 0.300, 0.9)
                .word("Signature", 0.100, 0.350, 0.9).word("Applicant", 0.180, 0.350, 0.9).build();
    }

    private static RedactionTarget cover(int page, String characters, EntityType kind) {
        return RedactionTarget.of(page, 0.210, 0.294, 0.035, 0.024).covering(new CoveredCharacters(characters, kind));
    }

    private static VisionPageResult.Item ssn(String characters, BoundingBox box) {
        return new VisionPageResult.Item(Kind.SSN, box, false, characters, "Employee SSN");
    }

    @Test
    @DisplayName("equal to a value covered on this page, its box off: characters lets it go; box holds it")
    void equalToACoveredValue() {
        List<RedactionTarget> covers = List.of(cover(1, "412-56-7788", EntityType.SSN));
        assertTrue(read(true, coveredSsnPage(), covers, ssn("412 56 7788", OFF)).isEmpty(), "characters: that value");
        assertTrue(held(read(false, coveredSsnPage(), covers, ssn("412 56 7788", OFF))), "box: off, held");
    }

    @Test
    @DisplayName("one character off a covered value: held in both positions")
    void oneCharacterOff() {
        List<RedactionTarget> covers = List.of(cover(1, "412-56-7788", EntityType.SSN));
        assertEquals(List.of(HELD), read(true, coveredSsnPage(), covers, ssn("412-56-7789", OFF)));
        assertEquals(List.of(HELD), read(true, coveredSsnPage(), covers, ssn("412-56-7789", SSN_PLACE)),
                "characters: a box on the cover lets nothing go");
        assertTrue(held(read(false, coveredSsnPage(), covers, ssn("412-56-7789", OFF))));
    }

    @Test
    @DisplayName("another page's covered value: held in both positions")
    void anotherPagesCover() {
        List<RedactionTarget> covers = List.of(cover(2, "412-56-7788", EntityType.SSN));
        assertEquals(List.of(HELD), read(true, coveredSsnPage(), covers, ssn("412-56-7788", OFF)));
        assertTrue(held(read(false, coveredSsnPage(), covers, ssn("412-56-7788", OFF))));
    }

    @Test
    @DisplayName("another kind's covered value with the same characters: characters holds it")
    void anotherKind() {
        List<RedactionTarget> covers = List.of(cover(1, "412-56-7788", EntityType.BANK_ACCOUNT_NUMBER));
        assertEquals(List.of(HELD), read(true, coveredSsnPage(), covers, ssn("412-56-7788", OFF)));
        assertEquals(List.of(HELD), read(true, coveredSsnPage(), covers, ssn("412-56-7788", SSN_PLACE)),
                "characters: a box on that cover lets nothing go");
        List<RedactionTarget> unknown = List.of(RedactionTarget.of(1, 0.210, 0.294, 0.035, 0.024)
                .covering(new CoveredCharacters("412-56-7788")));
        assertEquals(List.of(HELD), read(true, coveredSsnPage(), unknown, ssn("412-56-7788", OFF)),
                "a cover whose kind is not known");
    }

    @Test
    @DisplayName("a licence or passport stands in for an ID: equal characters let it go under characters")
    void aStandIn() {
        List<RedactionTarget> covers = List.of(cover(1, "D1234567", EntityType.PASSPORT_NUMBER));
        VisionPageResult.Item id = new VisionPageResult.Item(Kind.GOVERNMENT_ID, OFF, false, "D1234567", "ID No.");
        assertTrue(read(true, coveredSsnPage(), covers, id).isEmpty(), "characters: that covered value");
        assertTrue(SecondCheck.equalToACoveredValue(id, covers, 1));
        assertFalse(SecondCheck.equalToACoveredValue(ssn("D1234567", OFF), covers, 1), "an SSN is no passport");
    }

    @Test
    @DisplayName("a readable copy of a covered value is held in both positions")
    void aReadableCopyIsHeld() {
        // The same value twice: covered at the top, left readable lower down.
        PageText page = new Page().word("Employee", 0.100, 0.300, 0.9).word("SSN", 0.150, 0.300, 0.9)
                .word("Spouse", 0.100, 0.500, 0.9).word("SSN", 0.150, 0.500, 0.9).word("412-56-7788", 0.212, 0.500, 0.9)
                .build();
        List<RedactionTarget> covers = List.of(cover(1, "412-56-7788", EntityType.SSN));
        for (boolean byCharacters : new boolean[]{true, false}) {
            for (BoundingBox box : List.of(SSN_PLACE, OFF)) {
                List<SecondCheck.Seen> seen = read(byCharacters, page, covers, ssn("412-56-7788", box));
                assertTrue(seen.stream().anyMatch(s -> s.type() == EntityType.SSN && s.box().top() > 0.45),
                        byCharacters + " " + box + ": the readable copy is held " + seen);
            }
        }
    }

    @Test
    @DisplayName("an SSN covered and a different SSN readable on the same row: the readable one is held")
    void aDifferentValueOnTheSameRow() {
        PageText page = new Page().word("Employee", 0.100, 0.300, 0.9).word("SSN", 0.150, 0.300, 0.9)
                .word("Spouse", 0.300, 0.300, 0.9).word("SSN", 0.350, 0.300, 0.9).word("503-21-4697", 0.400, 0.300, 0.9)
                .build();
        List<RedactionTarget> covers = List.of(cover(1, "412-56-7788", EntityType.SSN));
        for (boolean byCharacters : new boolean[]{true, false}) {
            List<SecondCheck.Seen> seen = read(byCharacters, page, covers, ssn("503-21-4697", SSN_PLACE));
            assertTrue(seen.stream().anyMatch(s -> s.type() == EntityType.SSN && s.box().left() > 0.38)
                    || seen.contains(HELD), byCharacters + ": " + seen);
        }
        assertTrue(read(true, page, covers, ssn("503-21-4697", SSN_PLACE)).stream()
                .anyMatch(s -> s.type() == EntityType.SSN && s.box().left() > 0.38), "characters: at the readable one");
    }

    @Test
    @DisplayName("an item without characters keeps the box rules: the same in both positions")
    void withoutCharacters() {
        List<RedactionTarget> covers = List.of(cover(1, "903-11-2468", EntityType.SSN));
        for (String bar : new String[]{"BLOCKED OUT", "REDACTED", null}) {
            assertEquals(read(false, coveredSsnPage(), covers, ssn(bar, SSN_PLACE)),
                    read(true, coveredSsnPage(), covers, ssn(bar, SSN_PLACE)), String.valueOf(bar));
        }
    }

    @Test
    @DisplayName("the model shared between checks of one file keeps its placement")
    void sharingKeepsThePlacement() {
        assertTrue(SecondCheck.sharing(model(true, VisionPageResult.read(1, MODEL, List.of(), false)), new HashMap<>())
                .placesByCharacters());
        assertFalse(SecondCheck.sharing(model(false, VisionPageResult.read(1, MODEL, List.of(), false)), new HashMap<>())
                .placesByCharacters());
    }

    // ------------------------------------------------------------------------------------------------- helpers

    /** Held: something to see, each a page check or an item for a person (box mode holds at the box). */
    private static boolean held(List<SecondCheck.Seen> seen) {
        return !seen.isEmpty() && seen.stream().allMatch(s -> s.type() == null || s.reason() != null);
    }

    private static VisionModelPort model(boolean byCharacters, VisionPageResult answer) {
        return new VisionModelPort() {
            @Override
            public VisionPageResult read(PageImagePort.PageImage image, int page) {
                return answer;
            }

            @Override
            public boolean placesByCharacters() {
                return byCharacters;
            }
        };
    }

    private static List<SecondCheck.Seen> read(boolean byCharacters, PageText words, List<RedactionTarget> targets,
                                               VisionPageResult.Item item) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model(byCharacters, answer), 1, words.text(), words, policy(),
                InputStream::nullInputStream, targets, List.of(), new LinkedHashSet<>(), Set.of());
    }

    /** A white page. */
    private static byte[] png() {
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
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN, EntityType.CREDIT_SCORE,
                EntityType.DRIVERS_LICENSE_NUMBER, EntityType.PASSPORT_NUMBER, EntityType.BANK_ACCOUNT_NUMBER), 0.80,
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
