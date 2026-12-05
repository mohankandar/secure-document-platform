package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageRouteRepository;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0228 (2) (design chat 5 Dec 15:45): with the Python reading as the platform's, the final check also reads its
 * vision pages of the finished file with it. A vision item whose characters the standard reading (Tesseract) has
 * nowhere, but the Python reading has, is placed and decided on those words, as on the standard ones: a readable value
 * there is held as itself. On neither: "not placed", held, as before. The other reading failing, or being the standard
 * one again (its fallback), places nothing more. The check's own reading stays the standard one. Made-up values.
 */
class Task0228FinalCheckOtherReadingTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final String SSN = "412-56-7788";
    /** The SSN's place on its row. */
    private static final BoundingBox SSN_PLACE = BoundingBox.of(0.212, 0.296, 0.06, 0.02);

    /** The standard reading: the label, and the handwritten digits after it misread (no run of the SSN's). */
    private static PageText standard() {
        return new Page().word("Employee", 0.100, 0.300, 0.9).word("SSN", 0.150, 0.300, 0.9)
                .word("AI2-SG-ZZ88", 0.215, 0.300, 0.4).word("Signature", 0.100, 0.350, 0.9)
                .word("Applicant", 0.180, 0.350, 0.9).build();
    }

    /** The Python reading of the same page: the digits too, readable, at their place. */
    private static PageText python() {
        return new Page().word("Employee", 0.100, 0.300, 0.9).word("SSN", 0.150, 0.300, 0.9)
                .word(SSN, 0.215, 0.300, 0.9).word("Signature", 0.100, 0.350, 0.9).word("Applicant", 0.180, 0.350, 0.9)
                .build();
    }

    private static VisionPageResult.Item ssn(String characters) {
        return new VisionPageResult.Item(Kind.SSN, SSN_PLACE, false, characters, "Employee SSN");
    }

    // ------------------------------------------------------------------------------------- the item, both ways

    @Test
    void aValueOnlyThePythonReadingReadsIsHeldAsItselfNotAsAPageNotPlaced() {
        List<SecondCheck.Seen> seen = read(standard(), python(), ssn(SSN));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.SSN, seen.get(0).type(), "held as the value it is, at its place");
        assertTrue(seen.get(0).reason() != null, "for a person to decide: " + seen.get(0));
        assertTrue(seen.get(0).box().left() > 0.2, "on the Python reading's words: " + seen.get(0).box());
    }

    @Test
    void theSameItemWithTheStandardReadingAloneIsNotPlaced() {
        // The red side: what the round saw (ITEMS_NOT_PLACED), and still what a STANDARD platform sees.
        assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)), read(standard(), null, ssn(SSN)));
    }

    @Test
    void charactersOnNeitherReadingAreStillNotPlaced() {
        assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)),
                read(standard(), python(), ssn("903-11-2468")));
    }

    @Test
    void anOtherReadingThatIsTheStandardOneAgainPlacesNothingMore() {
        // The reading service's fallback reads the page the standard way: the same words, the same answer as without.
        assertEquals(read(standard(), null, ssn(SSN)), read(standard(), standard(), ssn(SSN)));
    }

    @Test
    void anItemTheStandardReadingPlacesIsDecidedOnTheStandardWordsAsBefore() {
        // On the standard words already: the other reading is not looked at.
        PageText both = python();
        assertEquals(read(both, null, ssn(SSN)), read(both, standard(), ssn(SSN)));
    }

    // ------------------------------------------------------------------------------- the final check's readings

    @Test
    void withTheStandardPlatformReadingTheFinishedPageIsReadOnceTheStandardWay() {
        Readings readings = new Readings(false);
        check(readings, ReadingEngine.STANDARD);
        assertEquals(List.of(ReadingEngine.STANDARD), readings.byOcr);
    }

    @Test
    void withThePythonPlatformReadingTheVisionPagesAreReadWithItTooAndTheValueIsHeldAsItself() {
        Readings readings = new Readings(false);
        FinalPatternCheck.Result result = check(readings, ReadingEngine.PYTHON);
        assertEquals(List.of(ReadingEngine.STANDARD, ReadingEngine.PYTHON), readings.byOcr, "standard first, as before");
        assertEquals(List.of(Set.of(1)), readings.pythonPages, "only the picture page the model reads");
        assertEquals(1, result.pagesToCheck().size(), "the page goes to a person");
        assertEquals(EntityType.SSN, result.pagesToCheck().get(0).entityType(),
                "held as the SSN it is, not as a page not placed");
        assertEquals(ReadingEngine.STANDARD, ReadingScope.current());
    }

    @Test
    void whenThePythonReadingFailsThePageIsHeldNotPlacedAsBefore() {
        Readings readings = new Readings(true);
        FinalPatternCheck.Result result = check(readings, ReadingEngine.PYTHON);
        assertEquals(1, result.pagesToCheck().size(), "still held");
        assertEquals(List.of("UNREAD"), FinalPatternCheck.kindsOf(result.pagesToCheck().get(0)));
    }

    // ------------------------------------------------- the debug trace of a page not placed (design chat 18:00)

    @Test
    void theDebugTraceSaysWhyAnItemWasNotPlacedWithoutItsValue() {
        List<com.securedoc.platform.application.debug.DebugTrace.Entry> recorded = new ArrayList<>();
        com.securedoc.platform.application.debug.DebugTrace.install((target, entries, images, boxes) ->
                recorded.addAll(entries), false);
        try (var ignored = com.securedoc.platform.application.debug.DebugTrace.open(
                new com.securedoc.platform.application.debug.DebugTrace.Target("v6d-01", "a.pdf"), true)) {
            assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)),
                    read(standard(), python(), ssn("903-11-2468")));
        } finally {
            com.securedoc.platform.application.debug.DebugTrace.uninstall();
        }
        var notPlaced = recorded.stream().filter(e -> e.step().endsWith("vision.notPlaced")).toList();
        assertEquals(1, notPlaced.size(), recorded.toString());
        var data = notPlaced.get(0).data();
        assertEquals("SSN", data.get("kind"));
        assertEquals(9, data.get("ownDigits"));
        assertEquals(false, data.get("onStandardWords"));
        assertEquals(false, data.get("onOtherWords"));
        assertTrue(List.of("ON_ANOTHER_COVER", "BOX_NOT_TRUSTED", "NO_VALUE_IN_BOX").contains(data.get("why")), data.toString());
        assertTrue(!notPlaced.toString().contains("903") && !notPlaced.toString().contains("2468"),
                "the record holds no value: " + notPlaced);
    }

    @Test
    void theDigitDistanceCountsOneMissingOrChangedDigitAsOne() {
        assertEquals(0, SecondCheck.editDistance("412567788", "412567788"));
        assertEquals(1, SecondCheck.editDistance("41256778", "412567788"));
        assertEquals(1, SecondCheck.editDistance("412567789", "412567788"));
        assertEquals(9, SecondCheck.editDistance("", "412567788"));
    }

    // ------------------------------------------------------------------------------------------------- wiring

    private static List<SecondCheck.Seen> read(PageText words, PageText other, VisionPageResult.Item item) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, other, policy(TenantId.generate()),
                InputStream::nullInputStream, List.of(), List.of(), new LinkedHashSet<>(), Set.of());
    }

    /** The finished file: one picture page; its stored text and the standard reading lack the SSN's digits. */
    private static final class Readings implements TextExtractionPort {
        final boolean pythonFails;
        final List<ReadingEngine> byOcr = new ArrayList<>();
        final List<Set<Integer>> pythonPages = new ArrayList<>();

        Readings(boolean pythonFails) {
            this.pythonFails = pythonFails;
        }

        @Override
        public TextExtractionOutput extract(InputStream content, String mimeType) {
            return new TextExtractionOutput(List.of(standard()), standard().text().length(), false, true);
        }

        @Override
        public TextExtractionOutput extractByOcr(InputStream content, String mimeType, Set<Integer> pages) {
            byOcr.add(ReadingScope.current());
            if (ReadingScope.current() == ReadingEngine.PYTHON) {
                pythonPages.add(Set.copyOf(pages));
                if (pythonFails) throw new IllegalStateException("the reading failed");
                return new TextExtractionOutput(List.of(python()), python().text().length(), false, true);
            }
            return new TextExtractionOutput(List.of(standard()), standard().text().length(), false, true);
        }
    }

    private FinalPatternCheck.Result check(Readings readings, ReadingEngine platform) {
        TenantId tenant = TenantId.generate();
        SensitiveDataDetectionPort nothing = pages -> new SensitiveDataDetectionPort.DetectionOutput(List.of());
        PageRouteRepository routes = new PageRouteRepository() {
            @Override public void save(TenantId t, DocumentId d, List<PageRoute> r) { }
            @Override public List<PageRoute> findByDocument(TenantId t, DocumentId d) {
                return List.of(new PageRoute(1, PageRoute.Path.FAST, Set.of(), 0.88, List.of()));
            }
        };
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(ssn(SSN)), false);
        VisionModelPort model = (image, page) -> answer;
        return new FinalPatternCheck(readings, nothing).withVision(routes, images, model).withPlatformReading(platform)
                .run(tenant, DocumentId.generate(), policy(tenant), InputStream::nullInputStream, List.of(), List.of(),
                        List.of());
    }

    private static TenantRedactionPolicy policy(TenantId tenant) {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.SSN), 0.80, ReviewMode.UNCERTAIN_ONLY, true,
                Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true, new VisionSettings(true, 0.85));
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

    /** A read page built word by word: text, left, top, confidence. */
    private static final class Page {
        private final StringBuilder text = new StringBuilder();
        private final List<TextSpan> spans = new ArrayList<>();

        Page word(String word, double left, double top, double confidence) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(word);
            spans.add(new TextSpan(start, text.length(), left, top, 0.0075 * word.length(), 0.012, confidence));
            return this;
        }

        PageText build() {
            return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
        }
    }
}
