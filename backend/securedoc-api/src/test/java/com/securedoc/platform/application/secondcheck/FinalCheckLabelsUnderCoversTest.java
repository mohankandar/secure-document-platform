package com.securedoc.platform.application.secondcheck;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.business.ReviewMode;
import com.securedoc.platform.domain.business.TenantRedactionPolicy;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.detection.LocalRuleBasedDetectionAdapter;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A boxed card form: the card's label and number in one cell, the security code's small caption at the top of the cell
 * below with the code under it. The card's cover is taller than its row and runs over the caption, so on the finished
 * page the code stands with no label and the check that reads the finished page lets it through. With the switch on, the
 * original's words of letters under the covers name the values below them again; a value under a cover is never raised.
 * Made-up values; kinds and reasons asserted, never a value.
 */
class FinalCheckLabelsUnderCoversTest {
    private final TenantId tenant = TenantId.generate();
    private final DocumentId document = DocumentId.generate();

    private static final String ORIGINAL = "Cardholder: Pat Sample\nCredit Card # 4111 1111 1111 1111\nCVV\n737\n"
            + "Billing ZIP: 97201\n";
    /** Lines 1 and 2 are under the card's cover: gone from the finished page. */
    private static final String FINISHED = "Cardholder: Pat Sample\n\n\n737\nBilling ZIP: 97201\n";
    /** The card's cover: lines 1 and 2, the caption's line included. */
    private static final RedactionTarget TALL_CARD_COVER = new RedactionTarget(1, 0.04, 0.085, 0.6, 0.08);

    @Test
    void switchedOffACodeWhoseCaptionIsUnderACoverIsLetThroughAsBefore() {
        assertEquals("[]", kinds(check(false, original(ORIGINAL))));
    }

    @Test
    void aCaptionUnderAnotherValuesCoverStillNamesTheCodeBelowIt() {
        assertEquals("[CVV/p1/LEFT_READABLE]", kinds(check(true, original(ORIGINAL))));
    }

    @Test
    void aValueUnderACoverIsNeverRaisedFromTheOriginal() {
        List<Finding> held = check(true, original(ORIGINAL));
        assertTrue(held.stream().noneMatch(f -> f.entityType() == EntityType.CREDIT_CARD_NUMBER), kinds(held));
    }

    @Test
    void noOriginalGivenUnreadableOrWithoutTheCaptionChecksTheFinishedPageAsBefore() {
        assertEquals("[]", kinds(check(true, null)));
        assertEquals("[]", kinds(check(true, n -> null)));
        assertEquals("[]", kinds(check(true, n -> {
            throw new IllegalStateException("not read");
        })));
        assertEquals("[]", kinds(check(true, original(FINISHED))));
    }

    @Test
    void aHitThatStartsOnTheFinishedTextIsKeptOnlyOneWhollyOnAddedLabelsIsDropped() {
        int finishedLength = 40;
        var acrossTheJoin = new com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity(
                "PERSON_NAME", 1, 35, 46, 0.9, "rules", "1");
        var onAddedLabels = new com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity(
                "CVV", 1, 41, 44, 0.9, "rules", "1");
        var onAnotherPage = new com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity(
                "CVV", 2, 41, 44, 0.9, "rules", "1");
        var kept = FinalPatternCheck.notOnlyOnAddedLabels(List.of(acrossTheJoin, onAddedLabels, onAnotherPage),
                Map.of(1, finishedLength));
        assertEquals(List.of(acrossTheJoin, onAnotherPage), kept);
    }

    @Test
    void addedLabelsStartOnALineOfTheirOwnAndEachRowOnItsOwnLine() {
        PageText finished = page("Total due\n");
        PageText original = page("Credit Card\nCVV Code\n");
        PageText labelled = FinalPatternCheck.withLabelsUnderCovers(finished, original,
                List.of(new RedactionTarget(1, 0.04, 0.04, 0.6, 0.1)));
        assertEquals("Total due\n\nCredit Card\nCVV Code", labelled.text());
    }

    private List<Finding> check(boolean on, Function<Set<Integer>, Map<Integer, PageText>> originals) {
        return new FinalPatternCheck(reading(FINISHED), new LocalRuleBasedDetectionAdapter()).withLabelsUnderCovers(on)
                .run(tenant, document, policy(), InputStream::nullInputStream, List.of(TALL_CARD_COVER), List.of(),
                        List.of(), Set.of(), List.of(), FinalPatternCheck.Moment.BEFORE_KEEPING, null, Set::of, originals)
                .pagesToCheck();
    }

    private static Function<Set<Integer>, Map<Integer, PageText>> original(String text) {
        return n -> n.contains(1) ? Map.of(1, page(text)) : Map.of();
    }

    /** A native-text page with a span per word on its line, so labels and values have places as in a real PDF. */
    private static PageText page(String text) {
        List<TextSpan> spans = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        int offset = 0;
        for (int line = 0; line < lines.length; line++) {
            Matcher word = Pattern.compile("\\S+").matcher(lines[line]);
            while (word.find()) {
                spans.add(new TextSpan(offset + word.start(), offset + word.end(), 0.05 + word.start() * 0.01,
                        0.05 + line * 0.04, (word.end() - word.start()) * 0.01, 0.03, 1.0));
            }
            offset += lines[line].length() + 1;
        }
        return new PageText(1, 612, 792, text, spans, TextExtractionPort.ExtractionSource.NATIVE_PDF_TEXT, 1.0);
    }

    private static TextExtractionPort reading(String text) {
        List<PageText> pages = List.of(page(text));
        return (content, mime) -> new TextExtractionPort.TextExtractionOutput(pages, text.length(), true);
    }

    private TenantRedactionPolicy policy() {
        return new TenantRedactionPolicy(tenant, EnumSet.of(EntityType.CVV, EntityType.CREDIT_CARD_NUMBER), 0.80,
                ReviewMode.UNCERTAIN_ONLY, true, Instant.now());
    }

    /** Kinds, pages and reasons only. */
    private static String kinds(List<Finding> held) {
        return held.stream().map(f -> f.entityType() + "/p" + f.location().pageNumber() + "/"
                + (f.placement() == null ? null : f.placement().reason())).toList().toString();
    }
}
