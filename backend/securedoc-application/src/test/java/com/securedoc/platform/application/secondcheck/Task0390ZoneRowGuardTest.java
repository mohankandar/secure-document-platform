package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.detection.ownlabel.MrzZone;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0390 (design chat 13 Dec 22:37; v6e-06 {@code -01-passport} p1 on Lambda, B's trace 13 Dec 16:59): with passport
 * numbers off, the final check's vision model read the zone's second row start (number, check digit, country) as an ID
 * with a box reaching past the number field; it was held and accepted as a stand-in licence. With the zone row guard on,
 * the zone's known lines hold the uncovered number as the zone's own position, so 0323 explains the item whatever its
 * box reaches. Made-up passport (TD3).
 */
class Task0390ZoneRowGuardTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final String NUMBER = "512345678";
    private static final String BIRTH = "750412";
    /** One of the zone's 44 places on the page. */
    private static final double PLACE = 0.86 / 44;
    /**
     * The model's box in round 18 (B's trace 16:59): 0.28 wide from row 2's start, past the number field, and tall
     * enough to take in row 1's misread start ("0USAMBN" there): a readable digit in the box that is no number field.
     */
    private static final BoundingBox WIDE = BoundingBox.of(0.070, 0.805, 0.280, 0.045);

    static String[] zone(String personal) {
        String l1 = pad("P<USADOE<<JANE<ANN", 44);
        String p = pad(personal, 14);
        String expiry = "300101";
        String l2 = NUMBER + cd(NUMBER) + "USA" + BIRTH + cd(BIRTH) + "F" + expiry + cd(expiry) + p + cd(p);
        String composite = l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 43);
        return new String[]{l1, l2 + cd(composite)};
    }

    static String original(String personal) {
        String[] z = zone(personal);
        return "PASSPORT\nSurname DOE\n" + z[0] + "\n" + z[1] + "\n";
    }

    private static String rowStart() {
        return zone("")[1].substring(0, 13);
    }

    @Test
    void v6e06TheRowStartWithPassportsOffIsNoLicenceWithTheGuardOn() {
        // Red before 0390: the number is marked covered although nothing covers it, the item is held (stand-in licence).
        assertFalse(read(item(rowStart(), WIDE), covers("", false), passportsOff(), "").isEmpty(),
                "guard off: held as before");
        assertTrue(read(item(rowStart(), WIDE), covers("", true), passportsOff(), "").isEmpty(),
                "guard on: explained by the zone, no hold");
        assertTrue(read(item(NUMBER + " " + rowStart().charAt(9) + " USA", WIDE), covers("", true), passportsOff(), "")
                .isEmpty(), "spaced as the model gives it");
    }

    @Test
    void passportsOnTheCoveredNumberIsNeverExplainedAway() {
        // The number has its own cover: the known lines mark it, so the zone does not explain an item that reads it.
        List<RedactionTarget> targets = new ArrayList<>(covers("", true, true));
        assertFalse(SecondCheck.explainedByZone(item(rowStart(), WIDE), targets, 1), "number covered: not the zone's own");
        assertTrue(targets.stream().anyMatch(t -> t.covered() != null && t.covered().kind() == EntityType.PASSPORT_NUMBER),
                "the number's cover is kept");
    }

    @Test
    void passportsOnANumberNotFoundAsTextIsStillHeld() {
        // C's review (22:53): with the kind on, the redaction service always marks the number (numberCovered), also
        // when no text finding reached it; the final check then holds the readable row start as before.
        assertFalse(read(item(rowStart(), WIDE), covers("", false), passportsOn(), "").isEmpty(),
                "passports on, number readable and marked: held");
    }

    @Test
    void personalDataHoldingADigitIsStillHeld() {
        String personal = "123456789";
        String reach = zone(personal)[1].substring(20, 40);
        BoundingBox box = BoundingBox.of(0.070 + 20 * PLACE, 0.830, 20 * PLACE, 0.020);
        assertFalse(SecondCheck.explainedByZone(item(reach, box), covers(personal, true), 1),
                "reaches the personal number: not explained");
    }

    @Test
    void anItemOffTheZoneOrWithOtherCharactersIsHeldAsBefore() {
        List<RedactionTarget> on = covers("", true);
        assertFalse(SecondCheck.explainedByZone(item(rowStart(), BoundingBox.of(0.070, 0.500, 0.450, 0.020)), on, 1),
                "away from the zone");
        String oneOff = "6" + rowStart().substring(1);
        assertFalse(SecondCheck.explainedByZone(item(oneOff, WIDE), on, 1), "one digit differs from the zone");
        assertFalse(SecondCheck.explainedByZone(item(null, WIDE), on, 1), "no characters");
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    private static List<RedactionTarget> covers(String personal, boolean guard) {
        return covers(personal, guard, false);
    }

    /**
     * The date of birth's cover on row 2 (and the number's, when passports are on), with the zone's known lines as the
     * redaction service gives them: the number marked unless the guard is on and nothing covers it.
     */
    private static List<RedactionTarget> covers(String personal, boolean guard, boolean numberCovered) {
        String text = original(personal);
        MrzZone.Zone zone = MrzZone.find(text).get(0);
        List<String> known = MrzZone.knownLines(text, zone, !guard || numberCovered);
        List<RedactionTarget> targets = new ArrayList<>();
        targets.add(RedactionTarget.of(1, 0.070 + 13 * PLACE, 0.830, 6 * PLACE, 0.020)
                .covering(new CoveredCharacters(BIRTH, EntityType.DATE_OF_BIRTH, known)));
        if (numberCovered) {
            targets.add(RedactionTarget.of(1, 0.070, 0.830, 9 * PLACE, 0.020)
                    .covering(new CoveredCharacters(NUMBER, EntityType.PASSPORT_NUMBER, known)));
        }
        return targets;
    }

    /**
     * The finished page, read by OCR: row 1 with its start misread ("P&lt;" as "0"); row 2 in short pieces (as on v6e-06: "0USAMBN", the number, "USA"; the
     * check digit unread), the covered date of birth gone. No piece is long enough to be read as a machine-readable line (0193).
     */
    private static PageText finished(String personal) {
        String[] z = zone(personal);
        return new Page().word("0" + z[0].substring(2, 8), 0.070, 0.800, 6 * PLACE, 0.020, 0.5)
                .word(z[0].substring(8), 0.070 + 8 * PLACE, 0.800, 36 * PLACE, 0.020, 0.9)
                .word(z[1].substring(0, 9), 0.070, 0.830, 9 * PLACE, 0.020, 0.5)
                .word(z[1].substring(10, 13), 0.070 + 10 * PLACE, 0.830, 3 * PLACE, 0.020, 0.6)
                .word(z[1].substring(19, 28), 0.070 + 19 * PLACE, 0.830, 9 * PLACE, 0.020, 0.6)
                .word(z[1].substring(28, 42), 0.070 + 28 * PLACE, 0.830, 14 * PLACE, 0.020, 0.4)
                .word(z[1].substring(42), 0.070 + 42 * PLACE, 0.830, 2 * PLACE, 0.020, 0.6)
                .build();
    }

    private static VisionPageResult.Item item(String text, BoundingBox box) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, box, false, text, null);
    }

    private static TenantRedactionPolicy passportsOff() {
        EnumSet<EntityType> kinds = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.NATIONAL_ID_NUMBER);
        return new TenantRedactionPolicy(TenantId.generate(), kinds, 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(),
                true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
    }

    private static TenantRedactionPolicy passportsOn() {
        EnumSet<EntityType> kinds = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.NATIONAL_ID_NUMBER, EntityType.PASSPORT_NUMBER);
        return new TenantRedactionPolicy(TenantId.generate(), kinds, 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(),
                true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
    }

    private static List<SecondCheck.Seen> read(VisionPageResult.Item item, List<RedactionTarget> targets,
                                               TenantRedactionPolicy policy, String personal) {
        PageText words = finished(personal);
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, number, asked) -> answer;
        PageImagePort images = (pdf, number, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, null, policy, InputStream::nullInputStream,
                targets, List.of(), new LinkedHashSet<>(), Set.of());
    }

    private static String pad(String s, int length) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < length) b.append('<');
        return b.toString();
    }

    private static char cd(String characters) {
        return (char) ('0' + MrzZone.checkDigit(characters));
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

    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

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
