package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.business.PageBatchSettings;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.finding.AiModel;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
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
 * Task 0210 (design chat 14:10): every page check of the final check's own vision names its cause in the finding (and
 * the log): a looped answer, items that could not be placed, an unusable answer, no model set. It holds exactly as
 * before: the same pages, and a looped answer is still not asked again. Kinds and codes only.
 */
class Task0210PageCheckCauseTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v2", "d".repeat(64));
    private static final BoundingBox DOB_PLACE = BoundingBox.of(0.1, 0.5, 0.3, 0.05);

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();
    private final List<Integer> asked = new ArrayList<>();
    private VisionPageResult answer;
    private boolean dobCovered = true;
    private VisionModelPort model;

    @Test
    void aLoopedAnswerIsOnePageCheckNamedReadInPartAndNotAskedAgain() {
        answer = VisionPageResult.readInPart(1, MODEL, List.of(new VisionPageResult.Item(
                VisionPageResult.Kind.DATE_OF_BIRTH, DOB_PLACE)));
        Finding held = onlyHeld(check(policy(true)));
        assertEquals("READ_IN_PART", held.placement().reason());
        assertEquals(List.of(1), asked, "not asked again");
    }

    @Test
    void itemsThatCouldNotBePlacedAreNamedAndAskedOnceMoreAsBefore() {
        answer = VisionPageResult.read(1, MODEL, List.of(), true);
        Finding held = onlyHeld(check(policy(true)));
        assertEquals(EntityType.UNREAD_PAGE, held.entityType());
        assertEquals("ITEMS_NOT_PLACED", held.placement().reason());
        assertEquals(List.of(1, 1), asked, "asked once more, as before");
    }

    @Test
    void anAnswerThatCantBeUsedIsNamed() {
        answer = VisionPageResult.notRead(1, "LV-AI-005", "ANSWER_NOT_READABLE");
        assertEquals("ANSWER_NOT_USABLE", onlyHeld(check(policy(true))).placement().reason());
    }

    @Test
    void noModelSetIsNamed() {
        answer = VisionPageResult.notRead(1, "LV-AI-006", "AI_NOT_CONFIGURED");
        assertEquals("MODEL_NOT_SET", onlyHeld(check(policy(true))).placement().reason());
    }

    @Test
    void aModelThatThrowsIsNamedNotAsked() {
        model = (image, page, kinds) -> {
            asked.add(page);
            throw new IllegalStateException("down");
        };
        assertEquals("MODEL_NOT_ASKED", onlyHeld(check(policy(true))).placement().reason());
    }

    @Test
    void aCleanAnswerHoldsNothingAsBefore() {
        answer = VisionPageResult.read(1, MODEL, List.of(), false);
        assertTrue(check(policy(true)).pagesToCheck().isEmpty());
    }

    private static Finding onlyHeld(FinalPatternCheck.Result result) {
        assertEquals(1, result.pagesToCheck().size(), result.pagesToCheck().toString());
        return result.pagesToCheck().get(0);
    }

    // ------------------------------------------------------------------------------------------------- wiring

    private FinalPatternCheck.Result check(TenantRedactionPolicy policy) {
        TextExtractionPort reading = (content, mime) -> new TextExtractionPort.TextExtractionOutput(List.of(
                new TextExtractionPort.PageText(1, 612, 792, "Handwritten note\nSSN [covered]\nDOB 67/09/1990", List.of(),
                        TextExtractionPort.ExtractionSource.OCR, 0.88),
                new TextExtractionPort.PageText(2, 612, 792, "Typed page without values", List.of(),
                        TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0)), 40, true);
        SensitiveDataDetectionPort nothing = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        PageRouteRepository routes = new PageRouteRepository() {
            @Override public void save(TenantId t, DocumentId d, List<PageRoute> r) { }
            @Override public List<PageRoute> findByDocument(TenantId t, DocumentId d) {
                // Page 1 went the fast way (OCR confidence 0.88) but was a picture; page 2 had its own text.
                return List.of(new PageRoute(1, PageRoute.Path.FAST, Set.of(), 0.88, List.of()),
                        new PageRoute(2, PageRoute.Path.FAST, Set.of(), null, List.of()));
            }
        };
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        VisionModelPort asking = model != null ? model : (image, page, kinds) -> {
            asked.add(page);
            return answer;
        };
        return new FinalPatternCheck(reading, nothing).withVision(routes, images, asking)
                .run(tenant, document, policy, () -> InputStream.nullInputStream(), List.of(), List.of(), List.of());
    }

    /** A white page; with the date covered, a black box where the model points. */
    private byte[] png() {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 200, 200);
        if (dobCovered) {
            g.setColor(Color.BLACK);
            g.fillRect(20, 100, 60, 10);
        }
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private TenantRedactionPolicy policy(boolean vision) {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.DATE_OF_BIRTH), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(vision, 0.85));
    }
}
