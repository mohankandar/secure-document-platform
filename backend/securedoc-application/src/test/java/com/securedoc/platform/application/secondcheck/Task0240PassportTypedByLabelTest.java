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
 * Task 0240 (P1, design chat 6 Dec 04:42; v6e-30's passport page, A's replays): through the final check's own reading
 * ({@link SecondCheck#readItems}), with passport numbers off and licence numbers on.
 * <ul>
 *   <li>The passport number under "Passport No.", which the model reports as an ID labelled "Passport No.", was typed a
 *   licence and held (accepted: the over-redaction). It is a passport number now: off, no hold.</li>
 *   <li>The model's "number + country" of the second machine-readable row stands inside the row OCR read as one word: it
 *   was "nowhere" (ITEMS_NOT_PLACED). It is found now, and 0199 (only the number field in the box) decides.</li>
 * </ul>
 * Places as on the replayed page; synthetic values.
 */
class Task0240PassportTypedByLabelTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final String NUMBER = "530184276";
    /** v6e-30: the model's box for the printed number, under its label. */
    private static final BoundingBox PRINTED = BoundingBox.of(0.351, 0.181, 0.101, 0.016);
    /** v6e-30: the model's box for the second machine-readable row's start. */
    private static final BoundingBox ROW_START = BoundingBox.of(0.110, 0.468, 0.202, 0.019);

    // ---------------------------------------------------------------------------------- the printed number by its label

    @Test
    void v6e30ThePassportNumberUnderItsLabelIsNoLicence() {
        assertTrue(read(passportPage("Passport", "No."), id(NUMBER, "Passport No.", PRINTED), false).isEmpty());
        assertTrue(read(passportPage("Passport", "Number"), id(NUMBER, "Passport #", PRINTED), false).isEmpty(),
                "other number words");
        assertTrue(read(passportPage("Aassport", "Ao."), id(NUMBER, "Passport No.", PRINTED), false).isEmpty(),
                "OCR's one-letter misreads of the page's label");
        assertTrue(read(passportPage("Passport", "No."), id("C" + NUMBER.substring(1), "Passport No.", PRINTED), false)
                .isEmpty(), "a letter in front");
    }

    @Test
    void passportNumbersOnItIsAPassportNumber() {
        List<SecondCheck.Seen> seen = read(passportPage("Passport", "No."), id(NUMBER, "Passport No.", PRINTED), true);
        assertTrue(seen.stream().noneMatch(s -> s.type() == EntityType.DRIVERS_LICENSE_NUMBER), seen.toString());
    }

    @Test
    void anythingElseIsStillALicence() {
        assertHeldAsLicence(read(passportPage("License", "No."), id(NUMBER, "Passport No.", PRINTED), false),
                "the page's label names a licence");
        assertHeldAsLicence(read(passportPage("Passport", "No."), id(NUMBER, "License No.", PRINTED), false),
                "the model's label names a licence");
        assertHeldAsLicence(read(passportPage("Passport", "No."), id(NUMBER, "Passport / DL No.", PRINTED), false),
                "the model's label names both");
        assertHeldAsLicence(read(passportPage("Passport", "No."), id(NUMBER, null, PRINTED), false), "no model label");
        assertHeldAsLicence(read(passportPage("Passport", "No.").word("DL", 0.60, 0.184, 0.015, 0.014),
                id(NUMBER, "Passport No.", PRINTED), false), "a licence word on the value's row");
        assertHeldAsLicence(read(passportPage("Passport", "No.").word("Driver", 0.45, 0.172, 0.04, 0.010),
                id(NUMBER, "Passport No.", PRINTED), false), "a licence word on the label's row");
        assertHeldAsLicence(read(passportPage("Passport", "No.", "53018427AB"),
                id("53018427AB", "Passport No.", PRINTED), false), "letters after the digits: a licence's shape");
        assertHeldAsLicence(read(passportPage("Passport", "No.", "5301842761"),
                id("5301842761", "Passport No.", PRINTED), false), "ten characters");
    }

    // ---------------------------------------------------------------------- the second machine-readable row's start

    @Test
    void v6e30TheRowStartInsideTheMrzWordIsFound() {
        assertTrue(read(firstReading(), mrzPage(), id(NUMBER + "USA", NUMBER + "USA", ROW_START), false).isEmpty(),
                "number + country, the check digit left out");
        assertTrue(read(firstReading(), mrzPage(), id(NUMBER + "4USA", NUMBER + "4USA", ROW_START), false).isEmpty(),
                "number + check digit + country");
        assertTrue(read(mrzPage(), id(NUMBER + "USA", NUMBER + "USA", ROW_START), false).isEmpty(),
                "one reading with the row: as before");
    }

    @Test
    void otherCharactersOrAWiderBoxAreStillHeld() {
        assertNotPlaced(read(firstReading(), mrzPage(), id("530184277USA", "530184277USA", ROW_START), false),
                "another number: nowhere, as before");
        assertNotPlaced(read(firstReading(), mrzPage(), id(NUMBER + "GBR", NUMBER + "GBR", ROW_START), false),
                "another country: nowhere, as before");
        assertNotPlaced(read(firstReading(), mrzPage(), id(NUMBER + "USA", NUMBER + "USA", ROW_START), true),
                "passport numbers on: as before");
    }

    /** Held as before (the page's words in the box decide the reason). */
    private static void assertNotPlaced(List<SecondCheck.Seen> seen, String why) {
        assertEquals(1, seen.size(), why + ": " + seen);
    }

    private static void assertHeldAsLicence(List<SecondCheck.Seen> seen, String why) {
        assertEquals(1, seen.size(), why + ": " + seen);
        assertEquals(EntityType.DRIVERS_LICENSE_NUMBER, seen.get(0).type(), why);
    }

    /** v6e-30's top block: "Type / Code", the label over the number, the surname row under it. */
    private static Page passportPage(String labelWord, String noWord) {
        return passportPage(labelWord, noWord, NUMBER);
    }

    private static Page passportPage(String labelWord, String noWord, String value) {
        return new Page().word("Type", 0.353, 0.131, 0.026, 0.022).word("USA", 0.381, 0.153, 0.039, 0.012)
                .word(labelWord, 0.353, 0.172, 0.049, 0.010).word(noWord, 0.407, 0.173, 0.017, 0.007)
                .word(value, 0.338, 0.185, 0.0122 * value.length(), 0.015, 0.0)
                .word("Surname", 0.350, 0.197, 0.054, 0.012);
    }

    /** v6e-30's first reading: only part of the first machine-readable row, nothing of the second. */
    private static Page firstReading() {
        return new Page().word("P<USAHOLLOWAY<<JORDAN<K<<", 0.124, 0.430, 0.375, 0.043);
    }

    /** v6e-30's other reading: the machine-readable rows, the first whole, the second in two words. */
    private static Page mrzPage() {
        return new Page().word("P<USAHOLLOWAY<<JORDAN<K<<<<<<<<<<<<<<<<<<<<<", 0.120, 0.445, 0.621, 0.014)
                .word(NUMBER + "4USA", 0.119, 0.472, 0.184, 0.017)
                .word("8203145M3105079<<<<<<<<<<<<<<02", 0.312, 0.469, 0.429, 0.021);
    }

    private static VisionPageResult.Item id(String text, String label, BoundingBox box) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, box, false, text, label);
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
                InputStream::nullInputStream, List.of(), List.of(), new LinkedHashSet<>(), Set.of());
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
