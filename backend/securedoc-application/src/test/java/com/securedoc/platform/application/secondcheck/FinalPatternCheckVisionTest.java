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
 * Task 0103 (owner's run 2, long-60 pages 23 and 32): OCR misread two handwritten dates of birth, so neither detection
 * nor the pattern search of the finished file saw them, and they were delivered. The final check now also asks the
 * vision model about the pages that were pictures in the original. Kinds only; no value anywhere.
 */
class FinalPatternCheckVisionTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v1", "d".repeat(64));
    private static final BoundingBox DOB_PLACE = BoundingBox.of(0.1, 0.5, 0.3, 0.05);

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();
    private final List<Integer> asked = new ArrayList<>();
    private VisionPageResult answer = VisionPageResult.read(1, MODEL,
            List.of(new VisionPageResult.Item(VisionPageResult.Kind.DATE_OF_BIRTH, DOB_PLACE)), false);
    private boolean dobCovered;
    private VisionModelPort model;
    private boolean visionOffForTests;

    @Test
    void aDateOfBirthOcrMisreadOnAPicturePageHoldsTheFile() {
        FinalPatternCheck.Result result = check(policy(true));
        assertEquals(List.of(1), asked, "only the page that was a picture in the original is read again");
        assertEquals(1, result.pagesToCheck().size());
        Finding held = result.pagesToCheck().get(0);
        // Task 0165 (DET-22): held as itself, with the model's box and the reason; the page's words are unknown here.
        assertEquals(EntityType.DATE_OF_BIRTH, held.entityType());
        assertEquals(1, held.location().pageNumber());
        assertTrue(held.location().hasBoundingBox());
        assertEquals("CHARACTERS_UNSURE", held.placement().reason());
        assertTrue(result.auditDetail().contains("p1:DOB"), result.auditDetail());
    }

    @Test
    void whatTheModelPointsAtUnderACoverIsNoHit() {
        dobCovered = true;
        assertTrue(check(policy(true)).pagesToCheck().isEmpty());
    }

    @Test
    void aModelThatCannotBeAskedHoldsThePageForAPerson() {
        answer = VisionPageResult.notRead(1, "LV-AI-004", "MODEL_NOT_INSTALLED");
        FinalPatternCheck.Result result = check(policy(true));
        assertEquals(List.of("UNREAD"), FinalPatternCheck.kindsOf(result.pagesToCheck().get(0)));
    }

    @Test
    void anAnswerThatCantBeUsedIsAskedOnceMore() {
        // The owner-files run: on handwritten pages the model's first answer was now and then unusable.
        VisionPageResult good = VisionPageResult.read(1, MODEL, List.of(), false);
        answer = VisionPageResult.notRead(1, "LV-AI-005", "ANSWER_NOT_READABLE");
        model = (image, page, kinds) -> {
            asked.add(page);
            return asked.size() == 1 ? answer : good;
        };
        assertTrue(check(policy(true)).pagesToCheck().isEmpty(), "the second answer is used");
        assertEquals(List.of(1, 1), asked);
    }

    @Test
    void task0196AnAnswerThatLoopedIsOnePageCheckAndIsNotAskedAgain() {
        // v6d-18: the check's answer marched down the page; asked again, a clean answer had cleared the page check.
        dobCovered = true;
        VisionPageResult clean = VisionPageResult.read(1, MODEL, List.of(), false);
        answer = VisionPageResult.readInPart(1, MODEL, List.of(new VisionPageResult.Item(
                VisionPageResult.Kind.DATE_OF_BIRTH, DOB_PLACE)));
        model = (image, page, kinds) -> {
            asked.add(page);
            return asked.size() == 1 ? answer : clean;
        };
        FinalPatternCheck.Result result = check(policy(true));
        assertEquals(List.of(1), asked, "not asked again");
        assertEquals(1, result.pagesToCheck().size());
        assertEquals(List.of("UNREAD"), FinalPatternCheck.kindsOf(result.pagesToCheck().get(0)), "one page check");
    }

    @Test
    void theDebugTraceKeepsTheFinalChecksOwnVisionItems() {
        // Task 0181 (A, QUEUE-C 11:34): a page replay gives the final check its own recorded answer back, so the check's
        // items are recorded under its own name, not mixed with detection's vision.decided.
        List<DebugTrace.Entry> recorded = new ArrayList<>();
        DebugTrace.install((target, entries, images, boxes) -> recorded.addAll(entries), false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6d-26", "a.pdf"), true)) {
            check(policy(true));
        } finally {
            DebugTrace.uninstall();
        }
        DebugTrace.Entry items = recorded.stream().filter(e -> e.step().equals("finalCheck.vision.decided"))
                .findFirst().orElseThrow();
        assertEquals(1, items.page());
        assertEquals(List.of(java.util.Map.of("kind", "DATE_OF_BIRTH", "checkLine", false,
                "box", List.of(0.1, 0.5, 0.3, 0.05))), items.data().get("items"));
        assertTrue(recorded.stream().noneMatch(e -> e.step().equals("vision.decided")));
    }

    @Test
    void task0190TheDebugTraceKeepsTheModelsOwnCharactersAndLabelWords() {
        // A recorded replay rebuilds the items from the trace; without these 0184's lift could never run there.
        answer = VisionPageResult.read(1, MODEL, List.of(new VisionPageResult.Item(VisionPageResult.Kind.DATE_OF_BIRTH,
                DOB_PLACE, false, "08/07/1970", "Date of Birth")), false);
        List<DebugTrace.Entry> recorded = new ArrayList<>();
        DebugTrace.install((target, entries, images, boxes) -> recorded.addAll(entries), false);
        try (DebugTrace.Scope ignored = DebugTrace.open(new DebugTrace.Target("v6d-06", "a.pdf"), true)) {
            check(policy(true));
        } finally {
            DebugTrace.uninstall();
        }
        DebugTrace.Entry items = recorded.stream().filter(e -> e.step().equals("finalCheck.vision.decided"))
                .findFirst().orElseThrow();
        assertEquals(List.of(java.util.Map.of("kind", "DATE_OF_BIRTH", "checkLine", false,
                "box", List.of(0.1, 0.5, 0.3, 0.05), "text", "08/07/1970", "labelWords", "Date of Birth")),
                items.data().get("items"));
    }

    @Test
    void withVisionSwitchedOffTheModelIsNotAsked() {
        assertTrue(check(policy(false)).pagesToCheck().isEmpty());
        assertEquals(List.of(), asked);
    }

    @Test
    void task0338TheTestOnlySwitchKeepsTheModelOffTheFinishedFileAndTheOcrReReadStays() {
        visionOffForTests = true;
        FinalPatternCheck.Result result = check(policy(true));
        assertEquals(List.of(), asked, "the vision model is not asked");
        assertTrue(result.pagesToCheck().isEmpty(), "what only the model would have seen is not held");
        assertEquals(1, result.pagesReread(), "the picture page is still read again by OCR");
        visionOffForTests = false;
        check(policy(true));
        assertEquals(List.of(1), asked, "the switch read at each check: back on, asked again");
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
                .withVisionOffForTests(() -> visionOffForTests)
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
