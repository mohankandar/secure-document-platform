package com.securedoc.platform.infrastructure.compliance;

import com.securedoc.platform.application.trial.TrialReportContent;
import com.securedoc.platform.application.trial.TrialReportContent.Bucket;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0303: the trial report PDF says what the content holds, in words, and on every page that it holds no values. */
class PdfBoxTrialReportAdapterTest {

    private static final Instant FROM = Instant.parse("2026-12-09T10:02:00Z");

    static TrialReportContent content(int deliveredDocuments, Integer volume) {
        List<TrialReportContent.PageLine> lines = List.of(
                new TrialReportContent.PageLine(2, 1, 3, true, List.of("PAGE_CHECK:TEXT_NOT_READABLE")),
                new TrialReportContent.PageLine(2, 1, 4, false, List.of("LOW_CONFIDENCE:DATE_OF_BIRTH")),
                new TrialReportContent.PageLine(3, 2, 1, false, List.of("SECOND_CHECK:CREDIT_CARD_NUMBER")));
        List<TrialReportContent.DocumentItems> delivered = new ArrayList<>();
        for (int i = 1; i <= deliveredDocuments; i++) {
            delivered.add(new TrialReportContent.DocumentItems(1, i, List.of(
                    new TrialReportContent.Item(1, "SSN", "HIDDEN", "TEXT", "AUTOMATIC", null),
                    new TrialReportContent.Item(2, "DATE_OF_BIRTH", "HIDDEN", "TEXT+VISION", "PERSON", "LOW_CONFIDENCE"))));
        }
        return new TrialReportContent("Trial entity", ZoneId.of("UTC"), FROM, FROM.plusSeconds(56 * 60),
                FROM.plusSeconds(60 * 60), "8 cores, 32 GB, no graphics card", volume,
                new TrialReportContent.Totals(41, 312, 1840,
                        Map.of(Bucket.DELIVERED, 296, Bucket.IN_REVIEW, 14, Bucket.STOPPED, 2),
                        Map.of(Bucket.DELIVERED, 35, Bucket.IN_REVIEW, 5, Bucket.STOPPED, 1), 0, List.of(), 1204, 30),
                List.of(new TrialReportContent.KindLine("SSN", 220, 212, 0, 8, 0, 0),
                        new TrialReportContent.KindLine("DATE_OF_BIRTH", 190, 180, 8, 0, 0, 2)),
                new TrialReportContent.Pages(3, 1, 2, List.of(
                        new TrialReportContent.ReasonCount("LOW_CONFIDENCE:DATE_OF_BIRTH", 1),
                        new TrialReportContent.ReasonCount("PAGE_CHECK:TEXT_NOT_READABLE", 1),
                        new TrialReportContent.ReasonCount("SECOND_CHECK:CREDIT_CARD_NUMBER", 1)), lines, 0, 1, 4),
                List.of(new TrialReportContent.CodeLine("LV-RED-005", 1, 2)), List.of(),
                new TrialReportContent.Checks(296, 296, 0, 296, 0, 0, 4),
                new TrialReportContent.Speed(FROM, FROM.plusSeconds(56 * 60), 18.0, 3.0,
                        volume == null ? null : new TrialReportContent.Estimate(volume, 60.0, 900, 320)),
                delivered);
    }

    private static List<String> pages(TrialReportContent content) throws Exception {
        try (PDDocument doc = Loader.loadPDF(new PdfBoxTrialReportAdapter().render(content))) {
            List<String> out = new ArrayList<>();
            PDFTextStripper strip = new PDFTextStripper();
            for (int i = 1; i <= doc.getNumberOfPages(); i++) {
                strip.setStartPage(i);
                strip.setEndPage(i);
                out.add(strip.getText(doc));
            }
            return out;
        }
    }

    @Test
    void pageOneIsTheSummaryInWords() throws Exception {
        String one = pages(content(3, 20_000)).get(0).replaceAll("\\s+", " ");
        assertTrue(one.contains("Your trial: 312 documents (1,840 pages) in 41 cases."), one);
        assertTrue(one.contains("Found and covered: 1,204 items."), one);
        assertTrue(one.contains("Social Security Number 212"), one);
        assertTrue(one.contains("Nothing readable was left behind."), one);
        assertTrue(one.contains("(296 files, 0 failed)"), one);
        assertTrue(one.contains("Delivered without a person: 30 of 41 cases."), one);
        assertTrue(one.contains("System reviews: 4 of 41 cases, 97.6 per 1,000 (target 0)."), one);
        assertTrue(one.contains("True reviews, where every page waiting is one no one can read: 1."), one);
        assertTrue(one.contains("Pages that need a person: 3 of 1,840 (0.2 %)"), one);
        assertTrue(one.contains("1 page no one can read"), one);
        assertTrue(one.contains("2 pages LexaVault could not decide alone."), one);
        assertTrue(one.contains("Stopped: 2. Refused at intake: 0 drops. Unaccounted: 0."), one);
        assertTrue(one.contains("100 documents in 18 minutes on this server (8 cores, 32 GB, no graphics card)"), one);
        assertTrue(one.contains("you said 20,000 documents a month"), one);
        assertTrue(one.contains("about 900 pages for a person a month (about 320 of them unreadable)"), one);
    }

    @Test
    void theDetailNamesEveryPageAndItemByNumberWithItsReasonInWords() throws Exception {
        String all = String.join("\n", pages(content(3, null))).replaceAll("\\s+", " ");
        assertTrue(all.contains("Case 2 · document 1 · page 3 · cannot be read: the text on the page could not be read"), all);
        assertTrue(all.contains("Case 2 · document 1 · page 4: not sure it is a date of birth"), all);
        assertTrue(all.contains("the second check found a credit card number"), all);
        assertTrue(all.contains("Stopped, LV-RED-005"), all);
        assertTrue(all.contains("Case 1 · document 3"), all);
        assertTrue(all.contains("decided by a person (held because: low confidence)"), all);
        assertFalse(all.contains("At your volume"), "no volume given: no estimate");
        assertTrue(all.contains("The server's hardware") == false, "hardware was given");
    }

    @Test
    void everyPageSaysItHoldsNoValues() throws Exception {
        List<String> pages = pages(content(200, 5000));
        assertTrue(pages.size() > 3, "a long report runs over several pages: " + pages.size());
        for (int i = 0; i < pages.size(); i++) {
            String p = pages.get(i).replaceAll("\\s+", " ");
            assertTrue(p.contains("Contains no values, file names or names read from your documents."), "page " + (i + 1));
            assertTrue(p.contains("Page " + (i + 1) + " of " + pages.size()), "page " + (i + 1));
        }
    }

    @Test
    void numbersAreGroupedAndSharesHaveOneDecimal() {
        assertEquals("1,840", PdfBoxTrialReportAdapter.n(1840));
        assertEquals("0.8 %", PdfBoxTrialReportAdapter.share(14, 1840));
        assertEquals("0 %", PdfBoxTrialReportAdapter.share(0, 0));
        assertEquals("18 minutes", PdfBoxTrialReportAdapter.minutes(18.2));
        assertEquals("2.5 hours", PdfBoxTrialReportAdapter.minutes(150));
    }
}
