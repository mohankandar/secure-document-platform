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
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.domain.vision.VisionPageResult;
import com.securedoc.platform.domain.vo.Confidence;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Owner guardrail 14 Dec 15:52 (partial-page hold; design chat 15:59): with
 * {@code securedoc.redaction.final-check-every-page.enabled} on, the final check before keeping reads again the picture
 * pages a person finished, the page whose page check they cleared included. A person's word stands (the cleared page's
 * own "could not read" does not bring it back); anything else read there goes to a person. Off, and before review, as
 * before. Made-up values; one picture page whose finished text has no words at the vision item's place.
 */
class FinalCheckEveryPageTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v1", "d".repeat(64));
    private static final BoundingBox ON_NUMBER = BoundingBox.of(0.648, 0.280, 0.096, 0.014);

    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();
    private final List<String> readBy = new ArrayList<>();

    // ------------------------------------------------------------------------- a page a person finished (task 0119)

    @Test
    void offAPageAPersonFinishedIsNotReadAgain() {
        FinalPatternCheck.Result result = check(false, FinalPatternCheck.Moment.BEFORE_KEEPING, List.of(), valueLeft());
        assertFalse(readBy.contains("ocr"), "as before task 0119: not read again: " + readBy);
        assertTrue(result.pagesToCheck().isEmpty(), "nothing read, nothing held");
    }

    @Test
    void onAPageAPersonFinishedIsReadAgainAndAValueLeftThereGoesToAPerson() {
        FinalPatternCheck.Result result = check(true, FinalPatternCheck.Moment.BEFORE_KEEPING, List.of(), valueLeft());
        assertTrue(readBy.contains("ocr"), "read again by OCR: " + readBy);
        assertEquals(1, result.pagesToCheck().size(), "the value left goes to a person");
        assertEquals(Set.of(1), result.leftOnCheckedPages(), "named as left on a page a person checked");
    }

    @Test
    void onBeforeReviewNothingChanges() {
        FinalPatternCheck.Result result = check(true, FinalPatternCheck.Moment.BEFORE_REVIEW, List.of(), valueLeft());
        assertFalse(readBy.contains("ocr"), "the check before review is as before: " + readBy);
        assertTrue(result.pagesToCheck().isEmpty());
    }

    // ------------------------------------------------------------------- the page whose page check a person cleared

    @Test
    void theClearedUnreadablePageDoesNotComeBackOnlyBecauseTheCheckCannotReadItEither() {
        FinalPatternCheck.Result result = check(true, FinalPatternCheck.Moment.BEFORE_KEEPING,
                List.of(clearedPageCheck("TEXT_NOT_READABLE")), notRead());
        assertTrue(readBy.contains("ocr"), "the cleared page is read again: " + readBy);
        assertTrue(result.pagesToCheck().isEmpty(), "the person read it: its \"could not read\" stands, no loop");
    }

    @Test
    void aPageAPersonDidNotClearStillComesBackWhenTheCheckCannotReadIt() {
        // The control: the same answer on a page a person finished by deciding a value, not by clearing a page check.
        FinalPatternCheck.Result result = check(true, FinalPatternCheck.Moment.BEFORE_KEEPING, List.of(), notRead());
        assertEquals(1, result.pagesToCheck().size(), "a page check for a person, as for any page");
        assertEquals(EntityType.UNREAD_PAGE, result.pagesToCheck().get(0).entityType());
    }

    @Test
    void aValueTheCheckReadsOnTheClearedPageStillGoesToAPerson() {
        FinalPatternCheck.Result result = check(true, FinalPatternCheck.Moment.BEFORE_KEEPING,
                List.of(clearedPageCheck("TEXT_NOT_READABLE")), valueLeft());
        assertEquals(1, result.pagesToCheck().size(), "a value missed on the cleared page is caught");
        assertEquals(Set.of(1), result.leftOnCheckedPages());
    }

    // ------------------------------------------------- A's look 16:34: a value a person kept visible, its box drifted

    @Test
    void aValueAPersonKeptVisibleIsNotHeldAgainWhenTheReReadBoxDriftsALittle() {
        // The person dismissed (kept visible) the value with the review's box; the re-read finds it a little to the
        // right and lower, still sharing well over 0.3 of the smaller box: the person's word stands.
        BoundingBox reviewBox = BoundingBox.of(0.640, 0.276, 0.096, 0.014);
        FinalPatternCheck.Result result = check(true, FinalPatternCheck.Moment.BEFORE_KEEPING,
                List.of(keptVisible(reviewBox)), valueLeft());
        assertTrue(readBy.contains("ocr"), "the page is read again: " + readBy);
        assertTrue(result.pagesToCheck().isEmpty(), "the kept value does not go back to the person");
    }

    @Test
    void aValueOfTheSameKindElsewhereOnThatPageStillGoesToAPerson() {
        // The control: the person kept a value at another place of the page; the value read here is not theirs.
        BoundingBox elsewhere = BoundingBox.of(0.100, 0.700, 0.096, 0.014);
        FinalPatternCheck.Result result = check(true, FinalPatternCheck.Moment.BEFORE_KEEPING,
                List.of(keptVisible(elsewhere)), valueLeft());
        assertEquals(1, result.pagesToCheck().size(), "held for a person");
    }

    /** A bank account a person kept visible on page 1 (dismissed, with its box). */
    private static Finding keptVisible(BoundingBox box) {
        Finding f = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.BANK_ACCOUNT_NUMBER,
                FindingLocation.withBounds(1, 0, 0, box), Confidence.of(0.9),
                new DetectorSource("vision", "v1"), FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        f.dismiss(ActorId.of(UUID.randomUUID()), "kept visible");
        return f;
    }

    // ------------------------------------------------------------------------------------------------- wiring

    private static VisionModelPort valueLeft() {
        return (image, page, asked) -> VisionPageResult.read(page, MODEL,
                List.of(new VisionPageResult.Item(VisionPageResult.Kind.BANK_ACCOUNT, ON_NUMBER)), false);
    }

    private static VisionModelPort notRead() {
        return (image, page, asked) -> VisionPageResult.notRead(page, "LV-AI-005", "ANSWER_NOT_READABLE");
    }

    /** Detection's page check on page 1, cleared by a person ("page checked"). */
    private static Finding clearedPageCheck(String cause) {
        Finding f = Finding.create(TenantId.generate(), DocumentId.generate(), EntityType.UNREAD_PAGE,
                FindingLocation.unlocated(1), Confidence.of(0.0), new DetectorSource("vision-page-check", cause),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        f.applyPlacement(FindingPlacement.forPerson(FindingPlacement.Reader.PAGE_CHECK, FindingPlacement.Method.CHECK,
                FindingPlacement.How.PAGE, cause));
        f.dismiss(ActorId.of(UUID.randomUUID()), "page checked");
        return f;
    }

    /** The finished page: a heading, and no words where the vision item is. */
    private static PageText finished() {
        String text = "Harborline Federal Savings Bank\nStatement of account";
        return new PageText(1, 612, 792, text, List.of(new TextSpan(0, 31, 0.1, 0.10, 0.25, 0.012, 0.95)),
                ExtractionSource.OCR, 0.92);
    }

    private FinalPatternCheck.Result check(boolean everyPage, FinalPatternCheck.Moment moment, List<Finding> dismissed,
                                           VisionModelPort vision) {
        TextExtractionPort reading = new TextExtractionPort() {
            @Override
            public TextExtractionOutput extract(InputStream content, String mimeType) {
                return new TextExtractionOutput(List.of(finished()), 40, true);
            }

            @Override
            public TextExtractionOutput extractReadable(InputStream content, String mimeType, Set<Integer> pages) {
                readBy.add("readable");
                return new TextExtractionOutput(List.of(finished()), 40, true);
            }

            @Override
            public TextExtractionOutput extractByOcr(InputStream content, String mimeType, Set<Integer> pages) {
                readBy.add("ocr");
                return new TextExtractionOutput(List.of(finished()), 40, true);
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
        return new FinalPatternCheck(reading, nothing).withVision(routes, images, vision).withEveryPage(everyPage)
                .run(tenant, document, policy(), () -> InputStream.nullInputStream(), List.of(), dismissed, List.of(),
                        Set.of(1), List.of(), moment, new java.util.concurrent.ConcurrentHashMap<>());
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
