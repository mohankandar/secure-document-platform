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
 * Task 0199 part 3 (design chat 4 Dec 04:24, LV-280 (2); benchmark v6d-14, v6d-24, v6b-08, v6b-14, v6b-24 with passport
 * numbers off): the final check's vision model typed the start of a passport's second machine-readable row (number,
 * check digit, country) a licence, held it, and accepted as proposed that covered the passport number (off: a must-not).
 * Digits in the box that are only that row's number field are a passport number: no hold. Any other readable digit in
 * the box is still held. Word places as in the v6d-14 replay (the row in fixed-width type, 44 places); made-up values.
 */
class Task0199PassportFieldTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));
    private static final double LEFT = 0.11925;
    /** One place of the machine-readable rows: the row is 0.6187 wide for 44 places. */
    private static final double PLACE = 0.6187 / 44;
    private static final String FIRST = "P<USAHARTWELL<<JONAS<K<<<<<<<<<<<<<<<<<<<<<<";
    /** The benchmark's box: the second row's start only. */
    private static final BoundingBox START = BoundingBox.of(0.11, 0.47, 0.202, 0.017);
    /** C's replay: the model boxed the whole second row. */
    private static final BoundingBox WHOLE = BoundingBox.of(0.114, 0.467, 0.623, 0.021);

    /**
     * The finished page: row 2 read as one word across the covered date of birth (OCR reads the cover as letters, as in
     * the replay); its centre lies right of the benchmark's box, so no word stands in that box.
     */
    private static Page passport() {
        return new Page().word("Passport", 0.30, 0.18, 0.95).word(FIRST, LEFT, 0.4455, 0.01)
                .word("4417293085USAMMEEEEEEIDM3104013<<<<<<<<<<<06", LEFT, 0.4727, 0.06);
    }

    @Test
    void theNumberFieldAloneIsAPassportNumberNotALicence() {
        assertTrue(VisionFindings.onlyAPassportNumberField(passport().build(), START));
        assertTrue(read(passport().build(), START, passportOff()).isEmpty(), "passport off: no hold");
    }

    @Test
    void withoutTheRuleTheSameBoxIsHeld() {
        // Passport numbers on: the rule does not apply, and the box is held as before (the test's red state).
        List<SecondCheck.Seen> seen = read(passport().build(), START, passportOn());
        assertEquals(1, seen.size(), seen.toString());
    }

    @Test
    void otherReadableDigitsOfTheRowAreStillHeld() {
        // The whole row boxed: the expiry date's digits are in the box too, so this rule excuses nothing. (Read as one
        // word the whole row is a machine-readable line, which 0193's MRZ_LINE drop already settles.)
        assertFalse(VisionFindings.onlyAPassportNumberField(passport().build(), WHOLE));
    }

    @Test
    void aReadableDateOfBirthInTheRowIsStillHeld() {
        // The date of birth left readable (one word, not covered): its places are past the number field.
        PageText page = new Page().word(FIRST, LEFT, 0.4455, 0.01)
                .word("4417293085USA7001019", LEFT, 0.4727, 0.06).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(page, BoundingBox.of(0.11, 0.47, 0.30, 0.017)));
    }

    @Test
    void rowsOcrReadAsSeveralWordsCountAcrossThem() {
        // Benchmark 4 Dec, v6-24 (replay b11-v624pp): the finished page's first row read only in part, the second split
        // after the number; the covered date of birth read as letters.
        PageText split = new Page().word("P<USAHARTWELL<<JONAS", LEFT, 0.4455, 0.86)
                .word("441729308", LEFT, 0.4727, 0.06).word("5USAMMEE", LEFT + 9.4 * PLACE, 0.4727, 0.06)
                .word("F3104013<<<<<<<<<<<<<<06", LEFT + 20 * PLACE, 0.4727, 0.27).build();
        assertTrue(VisionFindings.onlyAPassportNumberField(split, START));
        assertTrue(read(split, START, passportOff()).isEmpty(), "passport off: no hold");
        // The date of birth's first digits readable in the box, after the split: still held.
        PageText dob = new Page().word("P<USAHARTWELL<<JONAS", LEFT, 0.4455, 0.86)
                .word("441729308", LEFT, 0.4727, 0.06).word("5USA7001", LEFT + 9 * PLACE, 0.4727, 0.06).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(dob, START));
        // A first row that is no passport's ("I<", "ID"...): still held.
        PageText notP = new Page().word("I<USAHARTWELL<<JONAS", LEFT, 0.4455, 0.86)
                .word("441729308", LEFT, 0.4727, 0.06).word("5USAMMEE", LEFT + 9.4 * PLACE, 0.4727, 0.06).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(notP, START));
    }

    @Test
    void noFirstRowAboveOrAnotherNumberBesideIsStillHeld() {
        PageText noFirst = new Page().word("4417293085USA", LEFT, 0.4727, 0.06).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(noFirst, START), "no machine-readable first row: held");
        PageText beside = passport().word("D1234567", LEFT + 3 * PLACE, 0.4727, 0.9).build();
        assertFalse(VisionFindings.onlyAPassportNumberField(beside, START), "a licence-like number beside: held");
        assertFalse(VisionFindings.onlyAPassportNumberField(null, START), "the page's words unknown: held");
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private List<SecondCheck.Seen> read(PageText words, BoundingBox box, TenantRedactionPolicy policy) {
        VisionPageResult.Item item = new VisionPageResult.Item(Kind.GOVERNMENT_ID, box, false, "4417293085USA", "");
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

    /** A read page built word by word: text, left, top, confidence; each place {@link #PLACE} wide. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, PLACE * word.length(), 0.012, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
