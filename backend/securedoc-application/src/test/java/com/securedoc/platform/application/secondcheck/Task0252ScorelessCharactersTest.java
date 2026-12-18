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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0252 (P4, design chat 6 Dec 05:42; v6e-20 credit-auth, A's replay 6 Dec 03:09): the score was covered; the final
 * check's model gave "Model FICO 8" as its characters, which OCR reads as "Model" and "FICO 8" on two rows, so they stood
 * "nowhere" and the page was held ITEMS_NOT_PLACED. A credit-score item whose characters hold no run of three digits holds
 * no score: it is an item without characters, decided as those are. Made-up values.
 */
class Task0252ScorelessCharactersTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final RedactionTarget COVER = RedactionTarget.of(1, 0.215, 0.295, 0.040, 0.022)
            .covering(new CoveredCharacters("712", EntityType.CREDIT_SCORE));
    private static final BoundingBox ON_COVER = BoundingBox.of(0.213, 0.293, 0.042, 0.024);
    private static final BoundingBox BLANK = BoundingBox.of(0.588, 0.600, 0.05, 0.015);

    private static VisionPageResult.Item score(String text, BoundingBox box) {
        return new VisionPageResult.Item(Kind.CREDIT_SCORE, box, false, text, "Credit Score");
    }

    @Test
    void v6e20ScorelessCharactersOnTheCoverAreNoHold() {
        List<SecondCheck.Seen> seen = read(score("Model FICO 8", ON_COVER));
        assertTrue(seen.isEmpty(), "the covered score, no page check: " + seen);
    }

    @Test
    void scorelessCharactersOnBlankSpaceAreStillHeldAsAnItemWithoutCharacters() {
        List<SecondCheck.Seen> seen = read(score("Model FICO 8", BLANK));
        assertTrue(seen.stream().noneMatch(s -> SecondCheck.ITEMS_NOT_PLACED.equals(s.reason())), "not 'nowhere': " + seen);
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.CREDIT_SCORE, seen.get(0).type(), "held where it is: " + seen);
    }

    @Test
    void aThreeDigitRunNowhereIsStillNotPlaced() {
        // On the cover with characters that are not the covered value: "nowhere", as before (0225 (c)).
        List<SecondCheck.Seen> seen = read(score("FICO 734", ON_COVER));
        assertTrue(seen.stream().anyMatch(s -> SecondCheck.ITEMS_NOT_PLACED.equals(s.reason())), seen.toString());
    }

    @Test
    void onlyACreditScoreWithoutAThreeDigitRunIsChanged() {
        VisionPageResult.Item scoreless = score("Model FICO 8", ON_COVER);
        assertEquals(null, SecondCheck.withoutScorelessCharacters(scoreless).text());
        assertEquals("Credit Score", SecondCheck.withoutScorelessCharacters(scoreless).labelWords());
        VisionPageResult.Item withScore = score("FICO 8: 734", ON_COVER);
        assertSame(withScore, SecondCheck.withoutScorelessCharacters(withScore));
        VisionPageResult.Item ssn = new VisionPageResult.Item(Kind.SSN, ON_COVER, false, "Model FICO 8", "SSN");
        assertSame(ssn, SecondCheck.withoutScorelessCharacters(ssn));
        VisionPageResult.Item none = score(null, ON_COVER);
        assertSame(none, SecondCheck.withoutScorelessCharacters(none));
    }

    // ------------------------------------------------------------------------------------------------- helpers

    /** The finished page: the label beside the cover, "Model" and "FICO 8" on two rows, another score readable. */
    private static PageText finished() {
        List<Object[]> words = List.of(new Object[] {"Credit", 0.100, 0.300}, new Object[] {"Score", 0.150, 0.300},
                new Object[] {"Model", 0.300, 0.500}, new Object[] {"FICO", 0.300, 0.520}, new Object[] {"8", 0.340, 0.520},
                new Object[] {"Prior", 0.300, 0.400}, new Object[] {"655", 0.400, 0.400});
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Object[] w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            String word = (String) w[0];
            text.append(word);
            spans.add(new TextSpan(start, text.length(), (double) w[1], (double) w[2], 0.0075 * word.length(), 0.012,
                    0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    private static List<SecondCheck.Seen> read(VisionPageResult.Item item) {
        PageText words = finished();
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
        g.fillRect(43, 59, 8, 4);
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
