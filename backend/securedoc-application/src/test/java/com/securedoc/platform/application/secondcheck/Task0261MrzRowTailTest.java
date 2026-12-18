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
 * Task 0261 (P11; v6e-05's passport, A's replay on 57056166, 6 Dec 17:07): the final check's model reports the part of
 * the passport's second MRZ row after the date of birth (check digit, sex, expiry, check digit) as an ID. The platform's
 * reading has that part as one long word (0255 finds it there), whose centre lies outside the model's box, so the box
 * held no words: CHARACTERS_UNSURE. With passport numbers off that part is no value. Both ways: characters that are not
 * that part (no sex letter, too short), or no passport's first row: held as before. Places as in the replay; synthetic values.
 */
class Task0261MrzRowTailTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    /** The model's box: the tail's start only (the long word runs much further right). */
    private static final BoundingBox TAIL = BoundingBox.of(0.373, 0.468, 0.149, 0.018);
    private static final RedactionTarget MRZ_DOB = RedactionTarget.of(1, 0.300, 0.467, 0.089, 0.023)
            .covering(new CoveredCharacters("650812", EntityType.DATE_OF_BIRTH));

    /** The other (platform) reading of the finished page: the rows as long words. */
    private static Page platform(String tail) {
        return new Page().word("P<USAHOLLOWAY<<JORDAN<K<<<<<<<<<<<<<<<<<<<<<", 0.119, 0.443, 0.624, 0.018)
                .word("5301842764USA", 0.120, 0.470, 0.186, 0.017)
                .word(tail, 0.388, 0.469, 0.353, 0.021);
    }

    /** The standard reading: the tail broken into short, unsure pieces. */
    private static Page standard() {
        return new Page().word("P<USAHOLLOWAY<<JORDAN<K<<<<<", 0.119, 0.444, 0.380, 0.014, 0.9)
                .word("530184276", 0.119, 0.471, 0.124, 0.013, 0.0)
                .word("4USARBB", 0.248, 0.465, 0.150, 0.028, 0.0)
                .word("M310", 0.404, 0.473, 0.048, 0.012, 0.35)
                .word("507", 0.458, 0.465, 0.039, 0.028, 0.21)
                .word("9<<cccccccceccc<Q", 0.528, 0.474, 0.223, 0.013, 0.04);
    }

    @Test
    void v6e05TheRowsTailAfterTheBirthDateIsNoValueWithPassportNumbersOff() {
        // Red before 0261: held CHARACTERS_UNSURE (the platform reading's long word has its centre outside the box).
        List<SecondCheck.Seen> seen = read(platform("8M3105079<<<<<<<<<<<<<<6"), id("8M3105079"), false);
        assertTrue(seen.isEmpty(), "no hold: " + seen);
        assertTrue(read(platform("8F3105079<<<<<<<<<<<<<<6"), id("8F310507"), false).isEmpty(), "sex F, no check digit");
    }

    @Test
    void otherCharactersAreDecidedAsBefore() {
        assertTrue(!read(platform("8M3105079<<<<<<<<<<<<<<6"), id("830512345"), false).isEmpty(),
                "no sex letter: not the tail, held");
        assertTrue(!read(platform("8M3105079<<<<<<<<<<<<<<6"), id("8M31050"), false).isEmpty(),
                "too short: held");
        assertTrue(!read(new Page().word("5301842764USA", 0.120, 0.470, 0.186, 0.017)
                .word("8M3105079<<<<<<<<<<<<<<6", 0.388, 0.469, 0.353, 0.021), id("8M3105079"), false).isEmpty(),
                "no first row, no passport: held");
    }

    private static VisionPageResult.Item id(String text) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, TAIL, false, text, text);
    }

    private List<SecondCheck.Seen> read(Page other, VisionPageResult.Item item, boolean passportOn) {
        PageText words = standard().build();
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, number, asked) -> answer;
        PageImagePort images = (pdf, number, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, other.build(), policy(passportOn),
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

    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double width, double height) {
            return word(word, left, top, width, height, 0.9);
        }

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
