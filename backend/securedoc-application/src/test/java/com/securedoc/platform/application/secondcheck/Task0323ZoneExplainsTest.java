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
 * Task 0323 (owner's test 9 Dec 2026, owner-2026-12-09/3, TS-530781; MRZ switches on): a TD1 ID card whose zone was
 * confirmed and whose number and date of birth were covered (in the zone and on the front) went to Review: the final
 * check's vision model reported line 2's tail "72UTO&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;2" (expiry check digit, nationality, fillers,
 * composite check digit) as a driver's licence number, held CHARACTERS_UNSURE. Every position of a confirmed zone is
 * known; an item that is the zone's other positions is explained by it. One that differs from the zone, reaches a
 * covered value, or stands away from the zone is held as before. The card is the generator's (made-up values).
 */
class Task0323ZoneExplainsTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    /** The owner's case: what the model read on line 2 after the expiry date. */
    private static final String TAIL = "72UTO<<<<<<<<<2";
    /** Line 2's tail, where the model boxed it. */
    private static final BoundingBox TAIL_BOX = BoundingBox.of(0.300, 0.430, 0.260, 0.020);

    /** The generator's card zone (owner-2026-12-09 gen, {@code mrz()}): TD1, code I, issuer and nationality UTO. */
    static String[] zone() {
        String number = "L7K3P2M91";
        String l1 = pad("I<UTO" + number + cd(number), 30);
        String birth = "861104";
        String expiry = "320517";
        String head = birth + cd(birth) + "F" + expiry + cd(expiry) + "UTO" + pad("", 11);
        String composite = l1.substring(5, 30) + head.substring(0, 7) + head.substring(8, 15) + head.substring(18, 29);
        return new String[]{l1, head + cd(composite), pad("VALDEMAR<<ILSE<MARGIT", 30)};
    }

    /** The original page's text as the reading gives it: the card's front, then the zone's three lines. */
    static String original() {
        String[] z = zone();
        return "UTOPIA IDENTITY CARD\nDocument No: L7K3P2M91\nDate of birth: 04 NOV 1986\n" + z[0] + "\n" + z[1] + "\n"
                + z[2] + "\n";
    }

    @Test
    void theGeneratorsZoneIsConfirmedAndItsTailIsTheOwnersRead() {
        List<MrzZone.Zone> zones = MrzZone.find(original());
        assertEquals(1, zones.size(), "confirmed (every check digit passes)");
        List<String> known = MrzZone.knownLines(original(), zones.get(0));
        assertTrue(known.get(1).replaceAll("<+", "<").contains(TAIL.replaceAll("<+", "<")),
                "the model's read is line 2's tail: " + known.get(1).replace(MrzZone.COVERED, '#'));
    }

    @Test
    void ts530781TheZonesTailIsExplainedWithTheZoneCheckOn() {
        // Red before 0323: the same page and covers without the zone's known lines (the zone check off) are held.
        assertFalse(read(item(TAIL, TAIL_BOX), covers(false)).isEmpty(), "zone check off: held as before");
        assertTrue(read(item(TAIL, TAIL_BOX), covers(true)).isEmpty(), "zone check on: explained, no hold");
        assertTrue(read(item("72 UTO«««««««««2", TAIL_BOX), covers(true)).isEmpty(), "spaces and « as the model gives them");
        assertTrue(read(item("F3205172UTO<<<<<<<<<<<2", TAIL_BOX), covers(true)).isEmpty(), "with the expiry date");
    }

    @Test
    void whatTheZoneDoesNotExplainIsHeldAsBefore() {
        List<RedactionTarget> on = covers(true);
        assertFalse(read(item("72UTO<<<<<<<<<3", TAIL_BOX), on).isEmpty(), "differs from the zone (check digit): held");
        assertFalse(read(item("72uto<<<<<<<<<2", TAIL_BOX), on).isEmpty(), "characters no zone holds: held");
        assertFalse(read(item(TAIL, BoundingBox.of(0.300, 0.800, 0.260, 0.020)), on).isEmpty(),
                "the zone's characters away from the zone: held");
    }

    @Test
    void theRuleAlone() {
        List<RedactionTarget> on = covers(true);
        assertTrue(SecondCheck.explainedByZone(item(TAIL, TAIL_BOX), on, 1));
        assertTrue(SecondCheck.explainedByZone(item("VALDEMAR<<ILSE", BoundingBox.of(0.07, 0.46, 0.3, 0.02)), on, 1),
                "line 3 (names), one row below the covers");
        assertFalse(SecondCheck.explainedByZone(item("L7K3P2M91", BoundingBox.of(0.150, 0.400, 0.120, 0.020)), on, 1),
                "the covered number is no known position (its own cover decides it, 0225)");
        assertFalse(SecondCheck.explainedByZone(item(zone()[1].substring(0, 14), BoundingBox.of(0.070, 0.430, 0.230,
                0.020)), on, 1), "reaches the covered date of birth");
        assertFalse(SecondCheck.explainedByZone(item(TAIL, TAIL_BOX), on, 2), "another page");
        assertFalse(SecondCheck.explainedByZone(item("2UTO", TAIL_BOX), on, 1), "too short to tell");
        assertFalse(SecondCheck.explainedByZone(item(TAIL, TAIL_BOX), covers(false), 1), "no confirmed zone");
        assertFalse(SecondCheck.explainedByZone(item(null, TAIL_BOX), on, 1), "no characters");
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    /** The zone's number (line 1) and date of birth (line 2) covers; with the zone's known lines when the check is on. */
    private static List<RedactionTarget> covers(boolean zoneCheckOn) {
        List<String> known = zoneCheckOn ? MrzZone.knownLines(original(), MrzZone.find(original()).get(0)) : List.of();
        return List.of(
                RedactionTarget.of(1, 0.150, 0.400, 0.120, 0.020)
                        .covering(new CoveredCharacters("L7K3P2M91", EntityType.NATIONAL_ID_NUMBER, known)),
                RedactionTarget.of(1, 0.070, 0.430, 0.080, 0.020)
                        .covering(new CoveredCharacters("861104", EntityType.DATE_OF_BIRTH, known)));
    }

    /**
     * The finished page, read by OCR: the zone's lines with the covered values gone, line 2's tail broken into short,
     * unsure pieces (as the standard reading reads a zone line beside a cover; 0261's v6e-05 the same).
     */
    private static PageText finished() {
        String[] z = zone();
        return new Page().word("I<UTO", 0.070, 0.400, 0.070, 0.020, 0.9)
                .word(z[0].substring(14), 0.270, 0.400, 0.300, 0.020, 0.9)
                .word(z[1].substring(6, 14), 0.150, 0.430, 0.140, 0.020, 0.0)
                .word(z[1].substring(14, 18), 0.300, 0.426, 0.060, 0.028, 0.2)
                .word("cc<<cccccc<Q", 0.370, 0.432, 0.190, 0.014, 0.04)
                .word(z[2], 0.070, 0.460, 0.500, 0.020, 0.9)
                .build();
    }

    private static VisionPageResult.Item item(String text, BoundingBox box) {
        return new VisionPageResult.Item(Kind.GOVERNMENT_ID, box, false, text, null);
    }

    private static List<SecondCheck.Seen> read(VisionPageResult.Item item, List<RedactionTarget> targets) {
        PageText words = finished();
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, number, asked) -> answer;
        PageImagePort images = (pdf, number, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, null, policy(), InputStream::nullInputStream,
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

    private static TenantRedactionPolicy policy() {
        EnumSet<EntityType> kinds = EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH, EntityType.DRIVERS_LICENSE_NUMBER,
                EntityType.NATIONAL_ID_NUMBER);
        return new TenantRedactionPolicy(TenantId.generate(), kinds, 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(),
                true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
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
