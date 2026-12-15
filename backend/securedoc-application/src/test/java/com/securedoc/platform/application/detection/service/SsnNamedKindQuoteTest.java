package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisOutput;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisPolicy;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.AnalysisRequest;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort.DiscoveredSensitiveContent;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (owner 14 Dec 14:30; PoC passed 14:55): a held SSN-shaped value is let go only on the text AI's checked quote naming
 * a business number ({@code securedoc.detection.ssn-named-kind-quote.enabled}). Made-up values.
 */
class SsnNamedKindQuoteTest {

    private static final String PAGE = "Annual maintenance fee statement\nStatement reference 123-45-6789\n"
            + "Member: Pat Q. Sample\nTaxpayer ID 234-56-7891\n";
    private static final String REF = "123-45-6789";

    // ---- the quote check

    @Test
    void aQuoteNamingABusinessNumberOnThePageReleases() {
        assertTrue(rel("OTHER", "Statement reference 123-45-6789", REF, PAGE));
        assertTrue(rel("OTHER", "statement   reference\n123-45-6789", REF, PAGE), "spaces folded");
    }

    @Test
    void anythingElseHolds() {
        assertFalse(rel("SSN", "Statement reference 123-45-6789", REF, PAGE), "the model says SSN");
        assertFalse(rel("UNSURE", "Statement reference 123-45-6789", REF, PAGE), "unsure");
        assertFalse(rel("OTHER", "Service reference 123-45-6789", REF, PAGE), "quote not on the page");
        assertFalse(rel("OTHER", "Statement reference", REF, PAGE), "quote without the value");
        assertFalse(rel("OTHER", "Member: Pat Q. Sample", REF, PAGE), "no value, no business kind");
        assertFalse(rel("OTHER", "Taxpayer ID 234-56-7891", "234-56-7891", PAGE), "a tax-ID word");
        assertFalse(rel("OTHER", "", REF, PAGE), "empty quote");
    }

    @Test
    void aQuoteWithAnSsnWordHoldsEvenWhenItNamesABusinessNumber() {
        String page = "Reference number 123-45-6789 (your SSN)\n";
        assertFalse(rel("OTHER", "Reference number 123-45-6789 (your SSN)", REF, page));
    }

    /** The value's first place on the page (the tests' pages hold each value once, except where said). */
    private static boolean rel(String what, String quote, String value, String page) {
        int at = page.indexOf(value);
        return NamedKindQuote.releases(what, quote, page, at, at + value.length());
    }

    /** C's look 15:05: a quote about another copy of the same digits releases nothing at this place. */
    @Test
    void aQuoteAboutAnotherCopyReleasesNothingHere() {
        String page = "Please keep 123-45-6789 for your records.\nReference No. 123-45-6789\n";
        String quote = "Reference No. 123-45-6789";
        int first = page.indexOf(REF);
        int second = page.indexOf(REF, first + 1);
        assertFalse(NamedKindQuote.releases("OTHER", quote, page, first, first + REF.length()), "the sentence's copy");
        assertTrue(NamedKindQuote.releases("OTHER", quote, page, second, second + REF.length()), "the row's copy");
        assertTrue(NamedKindQuote.releases("OTHER", "reference  no.\n123-45-6789", page, second, second + REF.length()),
                "spaces and case folded");
    }

    @Test
    void theProductLogNamesOnlyThePhrase() {
        assertEquals("statement reference", NamedKindQuote.phrase("Statement reference for Pat Sample 123-45-6789"));
        assertEquals("", NamedKindQuote.phrase("Pat Sample 123-45-6789"));
    }

    @Test
    void theLoggedQuoteHoldsNoDigit() {
        assertEquals("Statement reference ###-##-####", NamedKindQuote.masked("Statement reference\n123-45-6789"));
    }

    // ---- the step

    private static PageText page(String text) {
        return new PageText(1, 612, 792, text, List.of(), ExtractionSource.OCR, 0.9);
    }

    private static DetectedEntity held(String text, String value, String reason) {
        int at = text.indexOf(value);
        return new DetectedEntity("SSN", 1, at, at + value.length(), 0.9, "own-label-rule", "1", reason, null);
    }

    /** A port that answers each ask with {@code answer} and records what was asked. */
    private static final class Stub implements SensitiveContentAnalysisPort {
        final List<AnalysisRequest> asked = new ArrayList<>();
        final Function<String, DiscoveredSensitiveContent> answer;

        Stub(Function<String, DiscoveredSensitiveContent> answer) {
            this.answer = answer;
        }

        @Override
        public AnalysisOutput analyze(AnalysisRequest request) {
            asked.add(request);
            List<DiscoveredSensitiveContent> out = new ArrayList<>();
            for (PageContent p : request.pages()) {
                DiscoveredSensitiveContent a = answer.apply(p.text());
                if (a != null) out.add(new DiscoveredSensitiveContent(a.entityType(), p.pageNumber(), a.matchedText(), "",
                        0.0, "stub", "1"));
            }
            return new AnalysisOutput(out);
        }
    }

    private static DiscoveredSensitiveContent says(String what, String quote) {
        return new DiscoveredSensitiveContent(what, 1, quote, "", 0.0, "stub", "1");
    }

    @Test
    void aHeldValueTheModelProvesIsLetGoAndTheOthersStay() {
        DetectedEntity ref = held(PAGE, REF, "OTHER_LABEL_CLAIMS");
        DetectedEntity tax = held(PAGE, "234-56-7891", "STRONG_SHAPE_NO_LABEL");
        Stub port = new Stub(t -> t.startsWith(REF) ? says("OTHER", "Statement reference 123-45-6789")
                : says("OTHER", "Taxpayer ID 234-56-7891"));
        List<DetectedEntity> out = SensitiveDataDetectionService.namedKindOutcome(port, List.of(ref, tax),
                Map.of(1, page(PAGE)), null, "doc").kept();
        assertEquals(List.of(tax), out);
        assertEquals(AnalysisPolicy.Ask.NAMED_KIND, port.asked.get(0).policy().ask());
        assertEquals(2, port.asked.get(0).pages().size());
        assertTrue(port.asked.get(0).pages().get(0).text().startsWith(REF + "\n"), "the value first, then its page");
    }

    @Test
    void aCoveredValueOrAnotherReasonIsNeverAsked() {
        DetectedEntity covered = held(PAGE, REF, null);
        DetectedEntity unsure = held(PAGE, REF, "CHARACTERS_UNSURE");
        Stub port = new Stub(t -> says("OTHER", "Statement reference 123-45-6789"));
        List<DetectedEntity> in = List.of(covered, unsure);
        assertSame(in, SensitiveDataDetectionService.namedKindOutcome(port, in, Map.of(1, page(PAGE)), null, "doc").kept());
        assertTrue(port.asked.isEmpty());
    }

    @Test
    void aFailureOrNoAnswerKeepsEveryHold() {
        List<DetectedEntity> in = List.of(held(PAGE, REF, "OTHER_LABEL_CLAIMS"));
        SensitiveContentAnalysisPort failing = request -> {
            throw new IllegalStateException("AI down");
        };
        assertSame(in, SensitiveDataDetectionService.namedKindOutcome(failing, in, Map.of(1, page(PAGE)), null, "doc").kept());
        assertSame(in, SensitiveDataDetectionService.namedKindOutcome(new Stub(t -> null), in, Map.of(1, page(PAGE)),
                null, "doc").kept());
        assertSame(in, SensitiveDataDetectionService.namedKindOutcome(new Stub(t -> says("SSN", "Statement reference 123-45-6789")),
                in, Map.of(1, page(PAGE)), null, "doc").kept());
    }
}
