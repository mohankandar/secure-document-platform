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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0253 (P-C3; v6d-23 credit-auth, C's live replay 6 Dec 07:16 on B's final tip): the final check's model gave a
 * CREDIT_SCORE item labelled "Model" with characters "FICO 8", boxed at the right of the score row where OCR's words lie
 * just outside the box. 0252 erased those characters before every decision, so 0195's "no score in the box's words nor in
 * the model's characters" could not drop it, and the empty box was held CHARACTERS_UNSURE. 0252 now applies to the
 * "nowhere" test only. Made-up values.
 */
class Task0253ScorelessOnlyNowhereTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final RedactionTarget COVER = RedactionTarget.of(1, 0.223, 0.315, 0.048, 0.019)
            .covering(new CoveredCharacters("712", EntityType.CREDIT_SCORE));
    /** v6d-23's box: right of the score row; OCR's "FICO" and "8" centred just right of it. */
    private static final BoundingBox MODEL_COLUMN = BoundingBox.of(0.637, 0.313, 0.053, 0.020);

    private static List<Object[]> row(double ficoLeft) {
        return List.of(new Object[] {"Credit", 0.092, 0.319, 0.047}, new Object[] {"Score", 0.136, 0.319, 0.041},
                new Object[] {"Model", 0.510, 0.321, 0.043}, new Object[] {"FICO", ficoLeft, 0.319, 0.039},
                new Object[] {"8", ficoLeft + 0.037, 0.319, 0.014}, new Object[] {"Loan", 0.10, 0.20, 0.03},
                new Object[] {"463-972612-519", 0.14, 0.20, 0.10}, new Object[] {"Section", 0.10, 0.26, 0.05},
                new Object[] {"604", 0.16, 0.26, 0.03}, new Object[] {"(a)", 0.20, 0.26, 0.02});
    }

    private static VisionPageResult.Item score(String text, String label) {
        return new VisionPageResult.Item(Kind.CREDIT_SCORE, MODEL_COLUMN, false, text, label);
    }

    @Test
    void v6d23FicoEightBesideTheBoxIsNoHold() {
        List<SecondCheck.Seen> seen = read(score("FICO 8", "Model"), row(0.700));
        assertTrue(seen.isEmpty(), "no score in the box's words nor in the model's characters: " + seen);
    }

    @Test
    void aScoreInTheCharactersIsStillHeld() {
        List<SecondCheck.Seen> seen = read(score("FICO 8: 734", "Model"), row(0.700));
        assertFalse(seen.isEmpty(), "characters with a possible score, empty box: held as before");
    }

    @Test
    void noCharactersAtAllIsStillHeld() {
        List<SecondCheck.Seen> seen = read(score(null, "Credit Score"), row(0.700));
        assertFalse(seen.isEmpty(), "an item without characters on an empty box: held as before");
    }

    // ------------------------------------------------------------------------------------------------- helpers

    /** The finished page: the given words, each {text, left, top, width}. */
    private static PageText finished(List<Object[]> row) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Object[] w : row) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            String word = (String) w[0];
            text.append(word);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], (double) w[3], 0.0149, 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    private static List<SecondCheck.Seen> read(VisionPageResult.Item item, List<Object[]> row) {
        PageText words = finished(row);
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        TenantRedactionPolicy policy = new TenantRedactionPolicy(TenantId.generate(),
                EnumSet.of(EntityType.CREDIT_SCORE, EntityType.SSN), 0.80, ReviewMode.UNCERTAIN_ONLY, true, Instant.now(),
                true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy, InputStream::nullInputStream,
                List.of(COVER), List.of(), new LinkedHashSet<>(), Set.of());
    }

    private static byte[] png() {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 200, 200);
        g.setColor(Color.BLACK);
        g.fillRect(45, 63, 9, 4);
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
