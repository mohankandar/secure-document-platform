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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0242 through the final check's own reading ({@link SecondCheck#readItems}), both ways: v6-16's date of birth,
 * covered by Find, re-reported by the vision model with its box a row higher than the cover, was held
 * CHARACTERS_UNSURE; it is that covered value now. A readable date in the same box is still held. Synthetic values.
 */
class Task0242OwnCoverReadTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final String DOB = "08/12/1965";
    private static final RedactionTarget COVER = RedactionTarget.of(1, 0.239, 0.382, 0.080, 0.018)
            .covering(new CoveredCharacters(DOB, EntityType.DATE_OF_BIRTH));
    private static final BoundingBox SHIFTED = BoundingBox.of(0.210, 0.366, 0.106, 0.022);

    @Test
    void v616TheShiftedBoxOnItsOwnCoverIsNoHold() {
        PageText page = new Page().word("D.O.B.", 0.15, 0.384).word("Applicant", 0.15, 0.30).build();
        assertTrue(read(page, dob(DOB)).isEmpty(), "the covered value: no hold");
    }

    @Test
    void aReadableDateInTheBoxIsStillHeld() {
        // A second date of birth, readable on its own label's row inside the model's box: held, as before 0242.
        PageText page = new Page().word("D.O.B.", 0.15, 0.370).word("03/04/1970", 0.22, 0.370).build();
        List<SecondCheck.Seen> seen = read(page, dob("03/04/1970"));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.DATE_OF_BIRTH, seen.get(0).type());
    }

    @Test
    void anotherDateThanTheCoveredOneIsStillHeld() {
        PageText page = new Page().word("D.O.B.", 0.15, 0.384).word("Applicant", 0.15, 0.30).build();
        assertEquals(1, read(page, dob("08/12/1966")).size());
    }

    private static VisionPageResult.Item dob(String text) {
        return new VisionPageResult.Item(Kind.DATE_OF_BIRTH, SHIFTED, false, text, "D.O.B.");
    }

    private List<SecondCheck.Seen> read(PageText words, VisionPageResult.Item item) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                List.of(COVER), List.of(), new LinkedHashSet<>(), Set.of());
    }

    /** A white page: the cover is not drawn, so only the targets say where it is. */
    private byte[] png() {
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
                EntityType.DRIVERS_LICENSE_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true,
                PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
    }

    /** A read page built word by word: text, left, top. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, 0.0075 * word.length(), 0.012, 0.9));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
