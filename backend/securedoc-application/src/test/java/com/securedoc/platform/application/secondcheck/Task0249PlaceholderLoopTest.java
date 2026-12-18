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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0249 (design chat P-C1; v6-18 credit-auth p1, READ_IN_PART in 8 rounds): before keeping, the final check's model
 * listed the covered credit score as "XXXX", one box on its own cover, 77 times to the answer limit; asked again it
 * answered nothing more. A page whose answer looped only on placeholders, each on its own cover (0242's guards with
 * 0246's placeholder rule), the next asking complete, is read in full. Any other loop is one page check as before.
 * Made-up values; places as in the replay.
 */
class Task0249PlaceholderLoopTest {

    private static final AiModel MODEL = new AiModel("vl:1", "second-check-vision-v3", "d".repeat(64));
    private static final String SCORE = "712";
    /** Find's cover over the score. */
    private static final RedactionTarget COVER = RedactionTarget.of(1, 0.215, 0.295, 0.040, 0.022)
            .covering(new CoveredCharacters(SCORE, EntityType.CREDIT_SCORE));
    /** The model's box for the covered score, a little off the cover (as in the replay). */
    private static final BoundingBox ON_COVER = BoundingBox.of(0.212, 0.291, 0.042, 0.024);

    private static VisionPageResult.Item placeholder(BoundingBox box) {
        return new VisionPageResult.Item(Kind.CREDIT_SCORE, box, false, "XXXX", "Credit Score");
    }

    @Test
    void v618APlaceholderLoopOnItsOwnCoverIsReadInFull() {
        VisionPageResult.Item looped = placeholder(ON_COVER);
        List<SecondCheck.Seen> seen = read(finished(), loopedOn(List.of(looped), looped), COVER);
        assertTrue(seen.isEmpty(), "no page check, no hold: " + seen);
    }

    @Test
    void aLoopWithoutItsLoopedItemsIsStillOnePageCheck() {
        // A loop of a value (a digit), a march, a cut-short second asking: the adapter names no looped items.
        VisionPageResult.Item item = placeholder(ON_COVER);
        List<SecondCheck.Seen> seen = read(finished(), VisionPageResult.readInPart(1, MODEL, List.of(item)), COVER);
        assertReadInPart(seen);
    }

    @Test
    void aLoopedItemOffItsCoverIsStillOnePageCheck() {
        VisionPageResult.Item off = placeholder(BoundingBox.of(0.60, 0.60, 0.04, 0.022));
        assertReadInPart(read(finished(), loopedOn(List.of(off), off), COVER));
    }

    @Test
    void aLoopedItemWithADigitIsStillOnePageCheck() {
        VisionPageResult.Item digits = new VisionPageResult.Item(Kind.CREDIT_SCORE, ON_COVER, false, SCORE,
                "Credit Score");
        assertReadInPart(read(finished(), loopedOn(List.of(digits), digits), COVER));
        VisionPageResult.Item none = new VisionPageResult.Item(Kind.CREDIT_SCORE, ON_COVER, false, null, "Credit Score");
        assertReadInPart(read(finished(), loopedOn(List.of(none), none), COVER));
    }

    @Test
    void anotherKindsCoverOrACoverWithoutItsValueIsStillOnePageCheck() {
        VisionPageResult.Item looped = placeholder(ON_COVER);
        RedactionTarget ssn = RedactionTarget.of(1, 0.215, 0.295, 0.040, 0.022)
                .covering(new CoveredCharacters(SCORE, EntityType.SSN));
        assertReadInPart(read(finished(), loopedOn(List.of(looped), looped), ssn));
        RedactionTarget unknown = RedactionTarget.of(1, 0.215, 0.295, 0.040, 0.022);
        assertReadInPart(read(finished(), loopedOn(List.of(looped), looped), unknown));
    }

    @Test
    void theCoveredValueReadableElsewhereIsStillOnePageCheck() {
        VisionPageResult.Item looped = placeholder(ON_COVER);
        assertReadInPart(read(finished(new Object[] {SCORE, 0.60, 0.70}), loopedOn(List.of(looped), looped), COVER));
    }

    @Test
    void oneOfTwoLoopedItemsNotOnItsCoverIsStillOnePageCheck() {
        VisionPageResult.Item on = placeholder(ON_COVER);
        VisionPageResult.Item off = placeholder(BoundingBox.of(0.60, 0.60, 0.04, 0.022));
        assertReadInPart(read(finished(), loopedOn(List.of(on, off), on, off), COVER));
    }

    @Test
    void aKindSwitchedOffIsStillOnePageCheck() {
        VisionPageResult.Item looped = placeholder(ON_COVER);
        assertReadInPart(read(finished(), loopedOn(List.of(looped), looped), EnumSet.of(EntityType.SSN), COVER));
    }

    @Test
    void aClearedLoopNoLongerLetsAnItemWithoutCharactersGo() {
        // 0205 (R6): on a looped page an item without characters goes with the page check. Once the loop is cleared there
        // is no page check, so such an item is held as on any page. Both ways:
        // (Design chat 04:42: every item must touch a cover for the loop to clear; this one barely touches the cover's
        // corner and stands on blank space.)
        VisionPageResult.Item blank = new VisionPageResult.Item(Kind.CREDIT_SCORE, BoundingBox.of(0.250, 0.312, 0.05,
                0.015));
        PageText withAScore = finished(new Object[] {"655", 0.40, 0.40});
        VisionPageResult.Item on = placeholder(ON_COVER);
        List<SecondCheck.Seen> cleared = read(withAScore, loopedOn(List.of(on), on, blank), COVER);
        assertEquals(1, cleared.size(), cleared.toString());
        assertEquals(EntityType.CREDIT_SCORE, cleared.get(0).type(), "the item is held: " + cleared);
        VisionPageResult.Item off = placeholder(BoundingBox.of(0.60, 0.80, 0.04, 0.022));
        List<SecondCheck.Seen> notCleared = read(withAScore, loopedOn(List.of(off), off, blank), COVER);
        assertEquals(VisionPageResult.READ_IN_PART, notCleared.get(0).reason(), notCleared.toString());
    }

    @Test
    void aLoopedBoxOverLessThanHalfItsCoverIsStillOnePageCheck() {
        // Design chat 04:42: half the cover's area or more. This box holds 37 % of it: enough for 0242's guard 1 (a
        // quarter), not for a loop.
        VisionPageResult.Item part = placeholder(BoundingBox.of(0.215, 0.295, 0.015, 0.022));
        assertTrue(SecondCheck.onItsOwnCover(EntityType.CREDIT_SCORE, part, finished(), List.of(COVER), 1),
                "0242's guards alone would take it");
        assertReadInPart(read(finished(), loopedOn(List.of(part), part), COVER));
        VisionPageResult.Item half = placeholder(BoundingBox.of(0.215, 0.295, 0.021, 0.022));
        assertTrue(read(finished(), loopedOn(List.of(half), half), COVER).isEmpty(), "half or more: read in full");
    }

    @Test
    void aSecondAskingThatAddsAReadableItemIsStillOnePageCheck() {
        // Design chat 04:42: an item off any cover (here a readable score the second asking added) keeps the page check,
        // and the item itself is decided as on any page.
        VisionPageResult.Item on = placeholder(ON_COVER);
        VisionPageResult.Item added = new VisionPageResult.Item(Kind.CREDIT_SCORE, BoundingBox.of(0.400, 0.400, 0.03,
                0.012), false, "655", "Credit Score");
        PageText withAScore = finished(new Object[] {"655", 0.40, 0.40});
        List<SecondCheck.Seen> seen = read(withAScore, loopedOn(List.of(on), on, added), COVER);
        assertReadInPart(seen);
        VisionPageResult.Item addedOnACover = new VisionPageResult.Item(Kind.SSN, BoundingBox.of(0.562, 0.159, 0.049,
                0.023), false, "XXXX", "Social Security number");
        RedactionTarget ssn = RedactionTarget.of(1, 0.562, 0.159, 0.049, 0.023)
                .covering(new CoveredCharacters("1234", EntityType.SSN));
        assertTrue(read(finished(), loopedOn(List.of(on), on, addedOnACover), COVER, ssn).isEmpty(),
                "an added item on a cover: read in full, the item decided as before");
    }

    @Test
    void onlyAPageReadInPartNamesLoopedItems() {
        VisionPageResult.Item looped = placeholder(ON_COVER);
        assertThrows(IllegalArgumentException.class, () -> new VisionPageResult(1, true, null, null, MODEL,
                List.of(looped), false, List.of(looped)));
        VisionPageResult inPart = VisionPageResult.readInPart(1, MODEL, List.of(looped), List.of(looped));
        assertEquals(List.of(looped), inPart.withItems(List.of()).looped(), "kept with other items");
        assertTrue(VisionPageResult.read(1, MODEL, List.of(looped), false).looped().isEmpty());
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private static VisionPageResult loopedOn(List<VisionPageResult.Item> looped, VisionPageResult.Item... items) {
        return VisionPageResult.readInPart(1, MODEL, List.of(items), looped);
    }

    private static void assertReadInPart(List<SecondCheck.Seen> seen) {
        assertEquals(1, seen.stream().filter(s -> VisionPageResult.READ_IN_PART.equals(s.reason())).count(),
                "one page check: " + seen);
    }

    /** The finished page: the label beside the cover, nothing readable on the cover, a heading. */
    private static PageText finished(Object[]... more) {
        List<Object[]> words = new ArrayList<>(List.of(new Object[] {"Credit", 0.100, 0.300},
                new Object[] {"Score", 0.150, 0.300}, new Object[] {"Authorization", 0.100, 0.100}));
        words.addAll(List.of(more));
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

    private static List<SecondCheck.Seen> read(PageText words, VisionPageResult answer, RedactionTarget... covers) {
        return read(words, answer, EnumSet.of(EntityType.CREDIT_SCORE, EntityType.SSN), covers);
    }

    private static List<SecondCheck.Seen> read(PageText words, VisionPageResult answer, Set<EntityType> kinds,
                                               RedactionTarget... covers) {
        VisionModelPort model = (image, page, asked) -> answer;
        PageImagePort images = (pdf, page, side) -> new PageImagePort.PageImage(png(), 200, 200);
        return SecondCheck.readItems(images, model, 1, words.text(), words, policy(kinds), InputStream::nullInputStream,
                List.of(covers), List.of(), new LinkedHashSet<>(), Set.of());
    }

    /** A white page with the score's cover in black. */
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

    private static TenantRedactionPolicy policy(Set<EntityType> kinds) {
        return new TenantRedactionPolicy(TenantId.generate(), EnumSet.copyOf(kinds), 0.80, ReviewMode.UNCERTAIN_ONLY,
                true, Instant.now(), true, PageBatchSettings.DEFAULTS, Set.of(), Set.of(), true,
                new VisionSettings(true, 0.85));
    }
}
