package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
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
import com.securedoc.platform.domain.finding.FindingPlacement;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0225 (design chat 5 Dec 11:05, fail closed): a model that reads a value but boxes it rows away (Gemma 3 on leak
 * trap 2: the credit score boxed 2-3 rows below it) is placed by its own characters on the finished page's words; its
 * box only picks the row. Characters found nowhere, with no value in the box: the page is held, never let go. Made-up
 * values.
 */
class Task0225FinalCheckPlacesByCharactersTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    /** The model's box, two rows below the score, on words with no digit. */
    private static final BoundingBox ROWS_AWAY = BoundingBox.of(0.100, 0.345, 0.12, 0.022);

    @Test
    void aReadableScoreBoxedRowsAwayIsHeldWhereItStands() {
        List<SecondCheck.Seen> seen = read(page(), item("655"));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.CREDIT_SCORE, seen.get(0).type());
        assertTrue(seen.get(0).box().top() < 0.31 && seen.get(0).box().left() > 0.20, "held at the value: " + seen.get(0).box());
        assertEquals(FindingPlacement.LEFT_READABLE, seen.get(0).reason());
    }

    @Test
    void ofTwoPlacesTheRowNearestTheBoxIsTaken() {
        PageText twice = new Page().word("Credit", 0.100, 0.300, 0.9).word("Score", 0.150, 0.300, 0.9)
                .word("655", 0.215, 0.300, 0.9).word("Signature", 0.100, 0.650, 0.9).word("Applicant", 0.180, 0.650, 0.9)
                .word("Credit", 0.100, 0.700, 0.9).word("Score", 0.150, 0.700, 0.9).word("655", 0.215, 0.700, 0.9)
                .build();
        List<SecondCheck.Seen> seen = read(twice, new VisionPageResult.Item(Kind.CREDIT_SCORE,
                BoundingBox.of(0.100, 0.645, 0.12, 0.022), false, "655", "Credit Score"));
        assertEquals(1, seen.size(), seen.toString());
        assertTrue(seen.get(0).box().top() > 0.68, "the row nearest the box: " + seen.get(0).box());
    }

    @Test
    void charactersFoundNowhereAreNeverLetGo() {
        // Held either way: at its box for a person (the box's words are no score), or, where those words decide no
        // value, as a page check (ITEMS_NOT_PLACED). Never let go.
        List<SecondCheck.Seen> seen = read(page(), item("812"));
        assertEquals(1, seen.size(), seen.toString());
        assertTrue(seen.get(0).type() == null || seen.get(0).reason() != null, "held: " + seen);
    }

    @Test
    void aBoxOnItsValueStaysWhereItIs() {
        BoundingBox onValue = BoundingBox.of(0.212, 0.296, 0.03, 0.02);
        List<SecondCheck.Seen> seen = read(page(), new VisionPageResult.Item(Kind.CREDIT_SCORE, onValue, false, "655",
                "Credit Score"));
        assertEquals(1, seen.size(), seen.toString());
        assertEquals(EntityType.CREDIT_SCORE, seen.get(0).type());
    }

    // ---------------------------------------------- the trusted box (design chat 5 Dec 12:20): (a), (b), (c)

    /** The SSN's place on the row, covered: no word there. */
    private static final BoundingBox SSN_PLACE = BoundingBox.of(0.212, 0.296, 0.03, 0.02);

    private static PageText coveredSsnPage() {
        return new Page().word("Employee", 0.100, 0.300, 0.9).word("SSN", 0.150, 0.300, 0.9)
                .word("Signature", 0.100, 0.350, 0.9).word("Applicant", 0.180, 0.350, 0.9).build();
    }

    private static PdfRedactionPort.RedactionTarget cover(String characters) {
        PdfRedactionPort.RedactionTarget place = PdfRedactionPort.RedactionTarget.of(1, 0.210, 0.294, 0.035, 0.024);
        return characters == null ? place : place.covering(new PdfRedactionPort.CoveredCharacters(characters));
    }

    @Test
    void c_aBoxOnTheCoverOfTheSameValueIsThatCoveredValue() {
        List<SecondCheck.Seen> seen = read(coveredSsnPage(), List.of(cover("412-56-7788")),
                new VisionPageResult.Item(Kind.SSN, SSN_PLACE, false, "412-56-7788", "Employee SSN"));
        assertTrue(seen.isEmpty(), "the covered SSN, re-reported: " + seen);
    }

    @Test
    void c_aWrongBoxOverTheCoverOfAnotherValueIsHeld() {
        // The design chat's test (11:40, 12:20): the model's characters are on no word of the page and its box lies on a
        // cover whose own value is another: the box is not trusted, no rule-out at it lets the item go.
        List<SecondCheck.Seen> seen = read(coveredSsnPage(), List.of(cover("903-11-2468")),
                new VisionPageResult.Item(Kind.SSN, SSN_PLACE, false, "412-56-7788", "Employee SSN"));
        assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)), seen);
    }

    @Test
    void c_aBoxOnACoverWithoutCharactersIsHeld() {
        // A box a person drew, or a value only the vision model read: no characters to compare, so not trusted.
        List<SecondCheck.Seen> seen = read(coveredSsnPage(), List.of(cover(null)),
                new VisionPageResult.Item(Kind.SSN, SSN_PLACE, false, "412-56-7788", "Employee SSN"));
        assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)), seen);
    }

    @Test
    void a_b_aBoxOnAnotherReadableValueIsHeldAndTheCharactersNeverPrinted() {
        // A model that boxes a value rows away: characters nowhere, the box on another row's number (no shared run): held as a page.
        PageText page = new Page().word("Employee", 0.100, 0.300, 0.9).word("SSN", 0.150, 0.300, 0.9)
                .word("Account", 0.100, 0.350, 0.9).word("4417", 0.180, 0.350, 0.9).build();
        List<SecondCheck.Seen> seen = read(page, List.of(), new VisionPageResult.Item(Kind.SSN,
                BoundingBox.of(0.178, 0.346, 0.03, 0.02), false, "412-56-7788", "Employee SSN"));
        assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)), seen);
        assertEquals("CoveredCharacters[****]", new PdfRedactionPort.CoveredCharacters("412-56-7788").toString());
        assertTrue(!cover("412-56-7788").toString().contains("7788"), "a cover never prints its value");
    }

    // ---------------------------------------- 0225b (A's replay 18:49): a word the model writes for a black bar

    @Test
    void b_aBarWordOnACoverIsNotHeldAsAValueStandingNowhere() {
        // "BLOCKED OUT" gets lookalike digits (O to 0, L to 1) but holds no real digit: not a value, so 0225 does not
        // hold it as standing nowhere on another value's cover; the checks after it see a covered place.
        for (String bar : List.of("BLOCKED OUT", "REDACTED", "[blacked out]")) {
            List<SecondCheck.Seen> seen = read(coveredSsnPage(), List.of(cover("903-11-2468")),
                    new VisionPageResult.Item(Kind.SSN, SSN_PLACE, false, bar, "Employee SSN"));
            assertTrue(!seen.contains(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)), bar + ": " + seen);
        }
    }

    @Test
    void b_theSameWordOffACoverIsDecidedOnThePagesWordsAsBefore0225() {
        // No cover: the item is decided on the page's words as before 0225, never held as "not placed" for a word.
        List<SecondCheck.Seen> seen = read(coveredSsnPage(), List.of(),
                new VisionPageResult.Item(Kind.SSN, SSN_PLACE, false, "BLOCKED OUT", "Employee SSN"));
        assertTrue(!seen.contains(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)), seen.toString());
    }

    @Test
    void b_aRealValueOnAnotherValuesCoverIsStillHeld() {
        // Unchanged by 0225b: the model's text holds real digits.
        List<SecondCheck.Seen> seen = read(coveredSsnPage(), List.of(cover("903-11-2468")),
                new VisionPageResult.Item(Kind.SSN, SSN_PLACE, false, "412-56-7788", "Employee SSN"));
        assertEquals(List.of(SecondCheck.Seen.unread(SecondCheck.ITEMS_NOT_PLACED)), seen);
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private static VisionPageResult.Item item(String characters) {
        return new VisionPageResult.Item(Kind.CREDIT_SCORE, ROWS_AWAY, false, characters, "Credit Score");
    }

    private static PageText page() {
        return new Page().word("Credit", 0.100, 0.300, 0.9).word("Score", 0.150, 0.300, 0.9)
                .word("655", 0.215, 0.300, 0.9).word("Signature", 0.100, 0.350, 0.9).word("Applicant", 0.180, 0.350, 0.9)
                .build();
    }

    private static List<SecondCheck.Seen> read(PageText words, VisionPageResult.Item item) {
        return read(words, List.of(), item);
    }

    private static List<SecondCheck.Seen> read(PageText words, List<PdfRedactionPort.RedactionTarget> targets,
                                               VisionPageResult.Item item) {
        VisionPageResult answer = VisionPageResult.read(1, MODEL, List.of(item), false);
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(), InputStream::nullInputStream,
                targets, List.of(), new LinkedHashSet<>(), Set.of());
    }

    /** A white page; with the value covered, a black box over "655". */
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
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.of(EntityType.CREDIT_SCORE, EntityType.SSN), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(),
                true, new VisionSettings(true, 0.85));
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
