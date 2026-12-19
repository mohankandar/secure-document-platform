package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.service.VisionFindings;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0206 (design chat 4 Dec 12:50; benchmark 4 Dec on {@code next} 93de3ec7, v6d-08): before the finished file is
 * kept, the final check's page words hold two readings of a passport's machine-readable rows, the OCR words and the
 * finished file's hidden text layer (one word per character, added as lines of its own). 0199's rule joined the row's
 * words across both readings, so the second row no longer started as one, and the box over the number field was held as
 * a licence (passport numbers off) and covered as proposed. The number field is now a place on the row, found on one
 * reading at a time. Word places as in the v6d-08 replay (o12-v6d08, BEFORE_KEEPING); made-up values.
 */
class Task0206MrzFieldPositionalTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));
    private static final double LEFT = 0.118;
    /** One place of the machine-readable rows (0.62 wide for 44 places), as the layer's characters stand. */
    private static final double PLACE = 0.0141;
    private static final String FIRST = "P<USAHARTWELL<<JONAS<K<<<<<<<<<<<<<<<<<<<<<<";
    private static final String NUMBER = "441729308";
    /** The benchmark's box (stored finding) and the box the final check decided on (with its margin). */
    private static final BoundingBox BENCHMARK = BoundingBox.of(0.112, 0.47, 0.235, 0.018);
    private static final BoundingBox DECIDED = BoundingBox.of(0.108, 0.468, 0.243, 0.022);

    /** The OCR reading before keeping: the first row cut short, the second split, the covered date read as letters. */
    private static Page ocrBeforeKeeping(Page page) {
        return page.line().word("P<USAHARTWELL<<JONAS<K<<<<<<", 0.119, 0.446, 0.379, 0.012, 0.88)
                .word("eococcomcmc", 0.584, 0.447, 0.153, 0.010, 0.0)
                .line().word(NUMBER, LEFT, 0.473, 0.124, 0.012, 0.69).word("5USAME", 0.248, 0.468, 0.126, 0.022, 0.0)
                .word("3", 0.418, 0.473, 0.009, 0.012, 0.52)
                .word("104013<<<ccccccccccccQ", 0.528, 0.473, 0.21, 0.012, 0.12);
    }

    /**
     * The hidden text layer, one word per character, after the OCR text. Row 2: the number, the check digit, then the
     * covered date of birth's place spread wide as letters, and the expiry date's digits over them.
     */
    private static Page layer(Page page) {
        page.line();
        for (int i = 0; i < FIRST.length(); i++) {
            page.word(FIRST.substring(i, i + 1), 0.119 + i * PLACE, 0.448, 0.014, 0.007);
        }
        page.line();
        for (int i = 0; i < NUMBER.length(); i++) {
            page.word(NUMBER.substring(i, i + 1), LEFT + i * PLACE, 0.476, 0.014, 0.007);
        }
        page.word("5", 0.246, 0.474, 0.045, 0.009);
        String letters = "USAMEEEE";
        double[] at = {0.291, 0.349, 0.402, 0.456, 0.523, 0.577, 0.630, 0.684};
        for (int i = 0; i < letters.length(); i++) page.word(letters.substring(i, i + 1), at[i], 0.474, 0.054, 0.009);
        String expiry = "3104013";
        for (int i = 0; i < expiry.length(); i++) {
            page.word(expiry.substring(i, i + 1), 0.419 + i * 0.013, 0.473, 0.013, 0.012);
        }
        return page;
    }

    private static PageText beforeKeeping() {
        return layer(ocrBeforeKeeping(new Page())).build();
    }

    @Test
    void theDoubleReadingBeforeKeepingIsStillTheNumberField() {
        assertTrue(VisionFindings.onlyAPassportNumberField(beforeKeeping(), BENCHMARK));
        assertTrue(VisionFindings.onlyAPassportNumberField(beforeKeeping(), DECIDED));
        assertTrue(read(beforeKeeping(), BENCHMARK, passportOff()).isEmpty(), "passport off: no hold");
        assertEquals(1, read(beforeKeeping(), BENCHMARK, passportOn()).size(), "passport on: the rule does not apply");
    }

    @Test
    void eachReadingAloneIsTheNumberFieldToo() {
        // Before review the page had no layer: OCR only, the second row read as one word stretched over the cover (its
        // check digit, placed by the word's own width, would stand past the field; placed by the row's type, in it).
        PageText ocrOnly = new Page().line().word(FIRST, 0.119, 0.446, 0.619, 0.012)
                .line().word(NUMBER, LEFT, 0.473, 0.124, 0.012, 0.76).word("5USAMEEEEF", 0.2455, 0.471, 0.493, 0.016, 0.0)
                .word("3", 0.418, 0.468, 0.0075, 0.022, 0.69).build();
        assertTrue(VisionFindings.onlyAPassportNumberField(ocrOnly, BENCHMARK));
        assertTrue(VisionFindings.onlyAPassportNumberField(layer(new Page()).build(), BENCHMARK), "the layer alone");
    }

    @Test
    void aReadableDigitPastTheFieldInEitherReadingIsHeld() {
        // The date of birth left readable in the layer: its first digit at place 13, inside the box.
        PageText dob = layer(ocrBeforeKeeping(new Page())).line().word("7", LEFT + 13 * PLACE, 0.476, 0.014, 0.007)
                .build();
        assertFalse(VisionFindings.onlyAPassportNumberField(dob, BENCHMARK));
        // The same in the OCR reading: "5USA7001" (no cover over the date).
        PageText ocrDob = new Page().line().word(FIRST, 0.119, 0.446, 0.619, 0.012)
                .line().word(NUMBER, LEFT, 0.473, 0.124, 0.012).word("5USA7001", 0.2455, 0.473, 0.113, 0.012).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(ocrDob, BENCHMARK));
    }

    @Test
    void digitsOverTheFieldThatNoReadingReadsAsTheRowAreHeld() {
        // A number on a line of its own over the field's place: not a second row's word, so held, wherever it stands.
        PageText other = layer(ocrBeforeKeeping(new Page())).line().word("D1234567", LEFT + PLACE, 0.474, 0.11, 0.01)
                .build();
        assertFalse(VisionFindings.onlyAPassportNumberField(other, BENCHMARK));
        // A second row whose start is no passport number's (a letter where the check digit stands): held.
        PageText noCheck = new Page().line().word(FIRST, 0.119, 0.446, 0.619, 0.012)
                .line().word(NUMBER + "XUSAMEEE", LEFT, 0.473, 0.24, 0.012).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(noCheck, BENCHMARK));
        // No first row above (the layer's first row and the OCR's left out): held.
        PageText noFirst = new Page().line().word(NUMBER, LEFT, 0.473, 0.124, 0.012)
                .word("5USAME", 0.248, 0.468, 0.126, 0.022).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(noFirst, BENCHMARK));
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private List<SecondCheck.Seen> read(PageText words, BoundingBox box, TenantRedactionPolicy policy) {
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.GOVERNMENT_ID, box, false, NUMBER + "5USA", "");
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy, InputStream::nullInputStream,
                List.of(), List.of(), new LinkedHashSet<>(), Set.of());
    }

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

    private static TenantRedactionPolicy passportOff() {
        return policy(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER));
    }

    private static TenantRedactionPolicy passportOn() {
        return policy(EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.PASSPORT_NUMBER));
    }

    private static TenantRedactionPolicy policy(EnumSet<EntityType> kinds) {
        return new TenantRedactionPolicy(TenantId.generate(), kinds, 0.80, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true,
                new VisionSettings(true, 0.85));
    }

    /** A read page built line by line, word by word: text, left, top, width, height (and confidence). */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page line() {
            if (!text.isEmpty()) text.append('\n');
            return this;
        }

        Page word(String word, double left, double top, double width, double height) {
            return word(word, left, top, width, height, 1.0);
        }

        /** With the reader's confidence (the replay's: OCR words of the machine-readable rows low, the layer's 1). */
        Page word(String word, double left, double top, double width, double height, double confidence) {
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') text.append(' ');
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
