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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
 * The final check's picture date of birth under another date's label, through {@link SecondCheck#readItems}: with the
 * switch on it is not held; off, or under its own birth label (left readable), it is held. Made-up name and date; a
 * white page, so only the words decide.
 */
class FinalCheckOtherDateHeldTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final BoundingBox BOX = BoundingBox.of(0.543, 0.174, 0.095, 0.025);

    @BeforeEach
    void on() {
        VisionFindings.finalCheckOtherDate(true);
    }

    /** Afterwards the switch is back at the app's default. */
    @AfterEach
    void backToDefault() {
        VisionFindings.finalCheckOtherDate(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.FINAL_CHECK_OTHER_DATE_DEFAULT));
    }

    @Test
    void aDateOfBirthUnderAWireDateLabelIsNotHeld() {
        assertTrue(read(form("Wire", "date"), "Wire date").isEmpty());
    }

    @Test
    void offItIsHeldAsBefore() {
        VisionFindings.finalCheckOtherDate(false);
        assertEquals(1, read(form("Wire", "date"), "Wire date").size());
    }

    @Test
    void underItsOwnBirthLabelAndLeftReadableItIsStillHeld() {
        List<SecondCheck.Seen> seen = read(form("Date", "of", "birth"), "Date of birth");
        assertEquals(1, seen.size());
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /**
     * The two-column form as the finished page's OCR read it: the label row ("Beneficiary", a faint "i", the date's
     * label), then a row of stamp ink read as faint marks ("Ce ~ _ nn a"; the "a" over the date), then the name and the
     * date. The marks hide the label from the rule at the box, so it holds the item CHARACTERS_UNSURE.
     */
    private static PageText form(String... label) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        add(text, spans, "Beneficiary", 0.094, 0.159, 0.082, 0.013, 0.91, false);
        add(text, spans, "i", 0.547, 0.157, 0.002, 0.0, 0.26, false);
        double left = 0.553;
        for (String l : label) {
            add(text, spans, l, left, 0.163, 0.0075 * l.length(), 0.007, 0.96, false);
            left += 0.0075 * l.length() + 0.008;
        }
        add(text, spans, "Ce", 0.133, 0.175, 0.018, 0.001, 0.05, true);
        add(text, spans, "~", 0.317, 0.175, 0.002, 0.0, 0.92, false);
        add(text, spans, "_", 0.342, 0.175, 0.006, 0.0, 0.0, false);
        add(text, spans, "nn", 0.483, 0.175, 0.055, 0.001, 0.30, false);
        add(text, spans, "a", 0.543, 0.175, 0.03, 0.005, 0.28, false);
        add(text, spans, "Jane", 0.098, 0.182, 0.04, 0.008, 0.93, true);
        add(text, spans, "Q.", 0.149, 0.182, 0.012, 0.007, 0.91, false);
        add(text, spans, "Doe", 0.174, 0.182, 0.03, 0.008, 0.96, false);
        add(text, spans, "3/14/79", 0.555, 0.183, 0.059, 0.008, 0.95, false);
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    private static void add(StringBuilder text, List<TextSpan> spans, String word, double left, double top,
                            double width, double height, double confidence, boolean newRow) {
        if (!text.isEmpty()) text.append(newRow ? '\n' : ' ');
        int start = text.length();
        text.append(word);
        spans.add(new TextSpan(start, text.length(), left, top, width, height, confidence));
    }

    private static List<SecondCheck.Seen> read(PageText words, String labelWords) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL,
                List.of(new VisionPageResult.Item(Kind.DATE_OF_BIRTH, BOX, false, "3/14/79", labelWords)), false);
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(white(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                List.of(), List.of(), new LinkedHashSet<>(), Set.of());
    }

    private static byte[] white() {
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
                EntityType.CREDIT_CARD_NUMBER, EntityType.BANK_ACCOUNT_NUMBER), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(true, 0.85));
    }

    @Test
    void aBirthLabelReadFaintlyBesideTheDateKeepsItHeld() {
        // "Wire date" over the date; "Date of birth" before it on its row, read faintly. Both labels claim the date: held.
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        add(text, spans, "Wire", 0.553, 0.163, 0.029, 0.007, 0.96, false);
        add(text, spans, "date", 0.59, 0.163, 0.029, 0.007, 0.96, false);
        add(text, spans, "Date", 0.43, 0.183, 0.03, 0.008, 0.30, true);
        add(text, spans, "of", 0.464, 0.183, 0.015, 0.008, 0.30, false);
        add(text, spans, "birth", 0.483, 0.183, 0.035, 0.008, 0.30, false);
        // The date read unsurely, so the item is held (CHARACTERS_UNSURE under its own label), not covered.
        add(text, spans, "3/14/79", 0.555, 0.183, 0.059, 0.008, 0.45, false);
        PageText page = new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        assertEquals(1, read(page, "Wire date").size());
    }
}
