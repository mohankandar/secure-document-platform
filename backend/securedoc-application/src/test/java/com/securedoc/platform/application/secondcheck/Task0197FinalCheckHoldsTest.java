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
 * Task 0197 (v6d round 20261204-064105: final-check holds sent 11 of 30 to Review): a box that holds a value already
 * covered, and no readable digit besides, is that covered value; a passport's machine-readable line is never another
 * kind. A readable value is still held; a box on blank space with no cover is still held. Made-up values.
 */
class Task0197FinalCheckHoldsTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));
    /** A W-2's SSN row: the label above, the value covered (no words on the row). */
    private static final BoundingBox ROW = BoundingBox.of(0.085, 0.154, 0.515, 0.02);
    // Task 0225 (c, design chat 13:08): a cover carries its own value's characters (read again from the original, in
    // memory only), as the product gives them for an SSN found in the text; the box on it is then trusted as that value.
    private static final RedactionTarget SSN_COVER = RedactionTarget.of(1, 0.100, 0.156, 0.10, 0.016)
            .covering(new com.securedoc.platform.application.port.out.PdfRedactionPort.CoveredCharacters("412-56-7890"));

    @Test
    void aWideBoxOverACoveredValueIsThatValue() {
        PageText page = new Page().word("Employee's", 0.090, 0.130, 0.9).word("SSN", 0.170, 0.130, 0.9).build();
        assertTrue(read(page, List.of(SSN_COVER), ssn(ROW, "412-56-7890")).isEmpty(), "the covered value: no hold");
    }

    @Test
    void aReadableValueInTheSameBoxIsStillHeld() {
        // The row's own label stands left of the box; a readable SSN on the row besides the covered one.
        PageText page = new Page().word("Employee's", 0.090, 0.130, 0.9).word("SSN", 0.040, 0.160, 0.9)
                .word("412-56-7890", 0.300, 0.160, 0.9).build();
        List<SecondCheck.Seen> seen = read(page, List.of(SSN_COVER), ssn(ROW, "412-56-7890"));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.SSN, seen.get(0).type());
    }

    @Test
    void aBoxOnBlankSpaceWithNoCoverIsStillHeld() {
        PageText page = new Page().word("Employee's", 0.090, 0.130, 0.9).word("SSN", 0.170, 0.130, 0.9).build();
        List<SecondCheck.Seen> seen = read(page, List.of(), ssn(ROW, "412-56-7890"));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals("CHARACTERS_UNSURE", seen.get(0).reason());
        RedactionTarget smallPart = RedactionTarget.of(1, 0.58, 0.156, 0.10, 0.016); // a cover mostly outside the box
        assertEquals(1, read(page, List.of(smallPart), ssn(ROW, "412-56-7890")).size(), "a cover outside: held");
    }

    @Test
    void aPassportsMachineReadableLineIsNoLicence() {
        BoundingBox line = BoundingBox.of(0.112, 0.47, 0.235, 0.018);
        PageText page = new Page().word("ET", 0.200, 0.472, 0.41).build();
        VisionPageResult.Item mrz = new VisionPageResult.Item(Kind.GOVERNMENT_ID, line, false,
                "X12345678<9USA7001019M3101012<<<<<<<<<<<<<<06", "");
        assertTrue(read(page, List.of(), mrz).isEmpty(), "the MRZ reader's line");
        VisionPageResult.Item licence = new VisionPageResult.Item(Kind.GOVERNMENT_ID, line, false, "D1234567", "DL");
        assertEquals(1, read(page, List.of(), licence).size(), "a licence number there is still held");
        // B's review (03:10): the MRZ reader missed the line and a number is still readable under its label: held.
        // (Without a label beside it the final check's box decision drops it as LABEL_NOT_RECOGNISED, since 0165.)
        PageText readable = new Page().word("DL", 0.080, 0.472, 0.9).word("L898902C3", 0.150, 0.472, 0.9).build();
        assertEquals(1, read(readable, List.of(), mrz).size(), "a readable number in the box is still held");
    }

    @Test
    void anIdCardsNameRowIsNoLicenceInTheFinalCheckEither() {
        // real-v3 (real-05, real-10, real-13): a row of words beside the licence label held as a licence,
        // BOX_WORDS_NOT_KIND. No number in the box nor in the model's characters: nothing there to cover.
        BoundingBox row = BoundingBox.of(0.457, 0.223, 0.148, 0.018);
        PageText page = new Page().word("DL", 0.420, 0.226, 0.9).word("WHITAKER,", 0.460, 0.226, 0.9)
                .word("JOAN", 0.540, 0.226, 0.9).build();
        assertTrue(read(page, List.of(), new VisionPageResult.Item(Kind.GOVERNMENT_ID, row, false, "WHITAKER, JOAN",
                "NAME")).isEmpty(), "both readers: no number");
        assertEquals(1, read(page, List.of(), new VisionPageResult.Item(Kind.GOVERNMENT_ID, row)).size(),
                "without the model's characters: held as before");
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private static VisionPageResult.Item ssn(BoundingBox box, String text) {
        return new VisionPageResult.Item(Kind.SSN, box, false, text, "Employee's social security number");
    }

    private List<SecondCheck.Seen> read(PageText words, List<RedactionTarget> targets, VisionPageResult.Item item) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                targets, List.of(), new LinkedHashSet<>(), Set.of());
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
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.SSN,
                EntityType.DRIVERS_LICENSE_NUMBER), 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true,
                PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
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
