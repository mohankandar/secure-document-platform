package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.domain.vision.VisionPageResult;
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
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0176 (DET-22, the v6d-26 leak): the final check's vision reading holds a labelled last four still readable on the
 * finished copy ("SSN XXX-XX-5130"), as it holds a full SSN, when the entity treats labelled last fours as sensitive.
 * A covered one (its digits gone from the page's words) and the setting off raise nothing. Made-up values.
 */
class Task0176FinalCheckLastFourTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v1", "d".repeat(64));
    private static final BoundingBox VALUE = BoundingBox.of(0.20, 0.30, 0.0825, 0.012);

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    @Test
    void aReadableLabelledLastFourOnAPicturePageIsHeldAsItself() {
        FinalPatternCheck.Result result = check(new String[] {"SSN", "XXX-XX-5130", "Pay", "Date"}, true);
        assertEquals(1, result.pagesToCheck().size());
        Finding held = result.pagesToCheck().get(0);
        assertEquals(EntityType.SSN, held.entityType());
        assertTrue(held.location().hasBoundingBox());
        assertEquals(FindingPlacement.LEFT_READABLE, held.placement().reason());
    }

    @Test
    void aCoveredLastFourAndTheSettingOffRaiseNothing() {
        assertTrue(check(new String[] {"SSN", "XXX-XX-", "Pay", "Date"}, true).pagesToCheck().isEmpty(),
                "its digits are covered");
        assertTrue(check(new String[] {"SSN", "XXX-XX-5130", "Pay", "Date"}, false).pagesToCheck().isEmpty(),
                "the entity does not treat last fours as sensitive");
        assertTrue(check(new String[] {"Tamika", "XXX-XX-5130", "Pay", "Date"}, true).pagesToCheck().isEmpty(),
                "no SSN label: no hit");
    }

    private FinalPatternCheck.Result check(String[] row, boolean lastFour) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double[] lefts = {0.10, 0.20, 0.45, 0.48};
        for (int i = 0; i < row.length; i++) {
            if (i > 0) text.append(' ');
            int start = text.length();
            text.append(row[i]);
            spans.add(new TextSpan(start, text.length(), lefts[i], 0.30, 0.0075 * row[i].length(), 0.012, 0.95));
        }
        TextExtractionPort reading = (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(
                new TextExtractionPort.PageText(1, 612, 792, text.toString(), spans,
                        TextExtractionPort.ExtractionSource.OCR, 0.88)), 40, true);
        SensitiveDataDetectionPort nothing = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        PageRouteRepository routes = new PageRouteRepository() {
            @Override public void save(TenantId t, DocumentId d, List<PageRoute> r) { }
            @Override public List<PageRoute> findByDocument(TenantId t, DocumentId d) {
                return List.of(new PageRoute(1, PageRoute.Path.FAST, Set.of(), 0.88, List.of()));
            }
        };
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(white(), 200, 200);
        VisionModelPort model = (image, page, asked) -> VisionPageResult.read(1, MODEL,
                List.of(new VisionPageResult.Item(VisionPageResult.Kind.SSN, VALUE)), false);
        TenantRedactionPolicy policy = new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN), 0.80,
                ReviewMode.UNCERTAIN_ONLY, lastFour, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(true, 0.85));
        return new FinalPatternCheck(reading, nothing).withVision(routes, images, model)
                .run(tenant, document, policy, () -> InputStream.nullInputStream(), List.of(), List.of(), List.of());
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
}
