package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0194 item 1 (v6d-16 {@code 582446342674-02}): the final check held the report reference as a bank account. The
 * finished page's searchable layer, the burn step's own OCR of the redacted image, had lost the whole row "Report Ref.
 * …", so the check's vision item on it found no words in its box and went to a person (unsure characters), who covered
 * it. A picture page the final check reads again is now read by OCR ({@code extractByOcr}), never by that layer: the
 * row is there, "Ref." claims the value and nothing is held. Made-up values.
 */
class Task0194FinalCheckReadsByOcrTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v1", "d".repeat(64));
    private static final BoundingBox ON_REFERENCE = BoundingBox.of(0.648, 0.280, 0.096, 0.014);
    private static final String BANK = "Harborline Federal Savings Bank";

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();
    private final List<String> readBy = new ArrayList<>();

    @Test
    void thePicturePageIsReadAgainByOcrAndTheReferenceIsNotHeld() {
        FinalPatternCheck.Result result = check(withRow());
        assertTrue(readBy.contains("ocr"), "read again by OCR: " + readBy);
        assertFalse(readBy.contains("readable"), "never by the searchable layer: " + readBy);
        assertTrue(result.pagesToCheck().isEmpty(), "Ref. claims the value: nothing held");
    }

    @Test
    void withoutTheRowTheSameItemIsHeldAsBefore() {
        // The control: what the final check did on the burn's own layer (no words in the box: a person).
        FinalPatternCheck.Result result = check(withoutRow());
        assertEquals(1, result.pagesToCheck().size(), "held for a person");
    }

    // ------------------------------------------------------------------------------------------------- wiring

    /** The burn's searchable layer: the reference row lost. */
    private static PageText withoutRow() {
        return page(BANK + "\nCredit Score Model FICO 8", List.of());
    }

    /** OCR of the finished page: the row is there. */
    private static PageText withRow() {
        String row = "Bureau Equifax Report Ref. 9489-686669-36";
        String text = BANK + "\n" + row;
        int at = BANK.length() + 1;
        List<TextSpan> spans = List.of(
                new TextSpan(0, BANK.length(), 0.1, 0.10, 0.25, 0.012, 0.95),
                span(text, at, "Bureau", 0.38),
                span(text, at, "Equifax", 0.43),
                span(text, at, "Report", 0.5118),
                span(text, at, "Ref.", 0.5594),
                span(text, at, "9489-686669-36", 0.6508));
        return page(text, spans);
    }

    private static TextSpan span(String text, int rowStart, String word, double left) {
        int start = text.indexOf(word, rowStart);
        return new TextSpan(start, start + word.length(), left, 0.2843, 0.0075 * word.length(), 0.012, 0.92);
    }

    private static PageText page(String text, List<TextSpan> spans) {
        return new PageText(1, 612, 792, text, spans, ExtractionSource.OCR, 0.92);
    }

    private FinalPatternCheck.Result check(PageText ocr) {
        TextExtractionPort reading = new TextExtractionPort() {
            @Override
            public TextExtractionOutput extract(InputStream content, String mimeType) {
                return new TextExtractionOutput(List.of(withoutRow()), 40, true);
            }

            @Override
            public TextExtractionOutput extractReadable(InputStream content, String mimeType, Set<Integer> pages) {
                readBy.add("readable");
                return new TextExtractionOutput(List.of(withoutRow()), 40, true);
            }

            @Override
            public TextExtractionOutput extractByOcr(InputStream content, String mimeType, Set<Integer> pages) {
                readBy.add("ocr");
                return new TextExtractionOutput(List.of(ocr), 40, true);
            }
        };
        SensitiveDataDetectionPort nothing = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        PageRouteRepository routes = new PageRouteRepository() {
            @Override public void save(TenantId t, DocumentId d, List<PageRoute> r) { }
            @Override public List<PageRoute> findByDocument(TenantId t, DocumentId d) {
                return List.of(new PageRoute(1, PageRoute.Path.VISION, Set.of(), 0.9, List.of()));
            }
        };
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 612, 792);
        VisionModelPort asking = (image, page, asked) -> VisionPageResult.read(1, MODEL,
                List.of(new VisionPageResult.Item(VisionPageResult.Kind.BANK_ACCOUNT, ON_REFERENCE)), false);
        return new FinalPatternCheck(reading, nothing).withVision(routes, images, asking)
                .run(tenant, document, policy(), () -> InputStream.nullInputStream(), List.of(), List.of(), List.of());
    }

    private static byte[] png() {
        BufferedImage image = new BufferedImage(612, 792, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 612, 792);
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN, EntityType.BANK_ACCOUNT_NUMBER), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(true, 0.85));
    }
}
