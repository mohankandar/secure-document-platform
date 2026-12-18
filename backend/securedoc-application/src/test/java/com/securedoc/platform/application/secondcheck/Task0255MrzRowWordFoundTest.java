package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0255 (P8, design chat 6 Dec 07:40; v6e-05's passport, A's replay 6 Dec 03:0x): the final check's model reported
 * a later part of the passport's second machine-readable row (check digit, sex, expiry: 9 characters) as an ID. OCR
 * read that part as one word of 24 characters with fillers, and the model's characters are only its start, so they stood
 * "nowhere"; the box lies partly on the row's covered date of birth (a cover of another value), so the page was held
 * ITEMS_NOT_PLACED. With passport numbers off they are found now; the rules after decide. Places as in the replay;
 * synthetic values.
 */
class Task0255MrzRowWordFoundTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final BoundingBox LATER = BoundingBox.of(0.373, 0.468, 0.370, 0.020);
    /** The row's date of birth, covered by Find (MRZ reader), between the row's two words. */
    private static final RedactionTarget MRZ_DOB = RedactionTarget.of(1, 0.310, 0.468, 0.075, 0.021)
            .covering(new CoveredCharacters("650812", EntityType.DATE_OF_BIRTH));

    private static Page passport(String secondWord) {
        return new Page().word("P<USAHOLLOWAY<<JORDAN<K<<<<<<<<<<<<<<<<<<<<<", 0.119, 0.443, 0.624, 0.018)
                .word("5301842764USA", 0.120, 0.470, 0.186, 0.017)
                .word(secondWord, 0.388, 0.469, 0.353, 0.021);
    }

    @Test
    void v6e05TheStartOfTheRowsLaterWordIsFound() {
        List<SecondCheck.Seen> seen = read(passport("8M3105079<<<<<<<<<<<<<<6"), id("8M3105079"), false);
        assertTrue(seen.isEmpty(), "found, then no rule holds it: " + seen);
    }

    @Test
    void otherwiseNowhereAsBefore() {
        assertNotPlaced(read(passport("8M3105079<<<<<<<<<<<<<<6"), id("8M3105078"), false), "other characters");
        assertNotPlaced(read(passport("8M3105079<<<<<<<<<<<<<<6"), id("M31050"), false), "not the word's start");
        assertNotPlaced(read(passport("8M3105079<<<<<<<<<<<<<<6"), id("8M310"), false), "fewer than six");
        assertNotPlaced(read(passport("8M3105079<<<<<<<<<<<<<<6"), id("8M3105079"), true), "passport numbers on");
        assertNotPlaced(read(new Page().word("5301842764USA", 0.120, 0.470, 0.186, 0.017)
                .word("8M3105079<<<<<<<<<<<<<<6", 0.388, 0.469, 0.353, 0.021), id("8M3105079"), false),
                "no first row: no passport");
    }

    private static void assertNotPlaced(List<SecondCheck.Seen> seen, String why) {
        assertTrue(seen.stream().anyMatch(s -> SecondCheck.ITEMS_NOT_PLACED.equals(s.reason())), why + ": " + seen);
    }

    private static VisionPageResult.Item id(String text) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, LATER, false, text, text);
    }

    private List<SecondCheck.Seen> read(Page page, VisionPageResult.Item item, boolean passportOn) {
        return read(page, null, item, passportOn);
    }

    private List<SecondCheck.Seen> read(Page page, Page other, VisionPageResult.Item item, boolean passportOn) {
        PageText words = page.build();
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, number, asked) -> answer;
        PageImagePort images = (pdf, number, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, other == null ? null : other.build(),
                policy(passportOn),
                InputStream::nullInputStream, List.of(MRZ_DOB), List.of(), new LinkedHashSet<>(), Set.of());
    }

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

    private static TenantRedactionPolicy policy(boolean passportOn) {
        EnumSet<EntityType> kinds = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER);
        if (passportOn) kinds.add(EntityType.PASSPORT_NUMBER);
        return new TenantRedactionPolicy(TenantId.generate(), kinds, 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(),
                true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
    }

    /** A read page built word by word: text, left, top, width, height. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double width, double height) {
            return word(word, left, top, width, height, 0.9);
        }

        /** v6e-30: the reading had the printed number at confidence 0 (characters unsure). */
        Page word(String word, double left, double top, double width, double height, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, width, height, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
