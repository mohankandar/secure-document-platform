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
 * v6e-06 (round 18, B's test 13 Dec 16:59: 3 of 3 on round 18, 0 of 3 on round 17): on the clean finished page (0343a)
 * the model's box over a passport's second machine-readable row was wider, and OCR's reading of the cover beside the
 * number field ("0USAMBN", confidence 0, lying over the row's own word) counted as a readable digit, so the number field
 * with passport numbers off was held as a licence and covered as proposed. An unread word over the row's word is no
 * reading; a readable one, or one beside the row, still is. Word places as in the trace; made-up characters.
 */
class V6e06ZoneRowUnreadWordTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));
    private static final String NUMBER = "504812736";
    /** The box the final check decided on. */
    private static final BoundingBox DECIDED = BoundingBox.of(0.111, 0.46, 0.288, 0.031);

    /** The finished page's reading: the first row, OCR's word on the cover (its own line), the second row. */
    private static PageText page(String coverWord, double coverLeft, double coverConfidence) {
        return new Page().line().word("P<USAQUILLAN<<MARA<J<<<<<<<<<<<<<<<<<<<<<<<<", 0.1226, 0.4418, 0.6176, 0.0203, 0.37)
                .line().word(coverWord, coverLeft, 0.4633, 0.1409, 0.0298, coverConfidence)
                .line().word(NUMBER + "2USA", 0.1223, 0.4694, 0.1827, 0.0189, 0.995)
                .word("2F2909107<<<<<<<<<<<<<<<0", 0.3873, 0.4679, 0.3527, 0.0227, 0.70).build();
    }

    @Test
    void anUnreadWordOverTheRowIsNoReadingSoTheNumberFieldIsNotHeld() {
        PageText v6e06 = page("0USAMBN", 0.2504, 0.0);
        assertTrue(VisionFindings.onlyAPassportNumberField(v6e06, DECIDED));
        assertTrue(read(v6e06, DECIDED, passportOff()).isEmpty(), "passport off: no hold");
        assertEquals(1, read(v6e06, DECIDED, passportOn()).size(), "passport on: the rule does not apply");
    }

    @Test
    void aReadableWordOverTheRowIsStillAReading() {
        assertFalse(VisionFindings.onlyAPassportNumberField(page("0USAMBN", 0.2504, 0.9), DECIDED));
    }

    @Test
    void aDigitAtThePersonalNumberPlacesIsStillHeld() {
        // The row read as one word to its end; a box reaching place 30 (the optional personal number): held.
        double place = 0.6176 / 44;
        PageText whole = new Page().line().word("P<USAQUILLAN<<MARA<J<<<<<<<<<<<<<<<<<<<<<<<<", 0.1226, 0.4418, 0.6176, 0.0203, 0.37)
                .line().word(NUMBER + "2USA" + "<<<<<<" + "2F2909107" + "123456<<<<<<<<0", 0.1223, 0.4694, 0.6176, 0.0189, 0.9)
                .build();
        assertTrue(VisionFindings.onlyAPassportNumberField(whole, BoundingBox.of(0.111, 0.46, 27.5 * place, 0.031)),
                "the field to the expiry's check digit: no value");
        assertFalse(VisionFindings.onlyAPassportNumberField(whole, BoundingBox.of(0.111, 0.46, 31 * place, 0.031)),
                "a digit at place 28 or later: held");
    }

    @Test
    void rowsOfThirtyPlacesKeepEveryDigitAtPlaces19To27Held() {
        // C's second look (17:14): in a TD1 card's second row, places 19-27 are optional data (a national ID or personal
        // number). The 19-27 rule counts only on a row read to 42 of 44 places, so rows of 30 places keep them held.
        double place = 0.6176 / 44;
        double width = 30 * place;
        BoundingBox wholeRow = BoundingBox.of(0.111, 0.46, width + 0.02, 0.031);
        // A passport-shaped pair read to 30 places only: the place is measured too small, nothing past the field is let go.
        PageText thirty = new Page().line().word("P<USAQUILLAN<<MARA<J<<<<<<<<<<", 0.1226, 0.4418, width, 0.0203, 0.9)
                .line().word(NUMBER + "2USA" + "<<<<<<" + "123456789<<", 0.1223, 0.4694, width, 0.0189, 0.9).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(thirty, wholeRow), "digits at places 19-27 of a 30-place row: held");
        // A TD1 card (first row "I<"): no passport's zone, every digit held.
        PageText card = new Page().line().word("I<USA" + NUMBER + "2<<<<<<<<<<<<<<<", 0.1226, 0.4418, width, 0.0203, 0.9)
                .line().word("7408122F1204159USA<123456789<6", 0.1223, 0.4694, width, 0.0189, 0.9).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(card, wholeRow), "a TD1 card's rows: held");
    }

    @Test
    void anUnreadWordBesideTheRowNotOverItStillCounts() {
        // Between the row's words (0.305 and 0.3873): under a quarter of its width over either; its digits are in the box.
        assertFalse(VisionFindings.onlyAPassportNumberField(page("7809", 0.276, 0.0), DECIDED));
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private List<SecondCheck.Seen> read(PageText words, BoundingBox box, TenantRedactionPolicy policy) {
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.GOVERNMENT_ID, box, false, NUMBER + "2USA", NUMBER + "2USA");
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page) -> answer;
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
