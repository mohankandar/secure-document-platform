package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.detection.service.PageBatchFindings.Candidate;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W10 (ts1w-13's AZ disclosure, round 20261214-173538): "Deposit paid by card <card> on <date>.", the vision model's card
 * box running on over "on <date>". With {@code securedoc.detection.vision-card-box-trim.enabled} on, the merged box is as
 * wide as the reader's card words. The row's lefts are the page's; the values are made up (a public test card).
 */
class VisionCardBoxTrimTest {

    private static final double TOP = 0.745;

    @AfterEach
    void off() {
        VisionFindings.cardBoxTrim(false);
    }

    /** Words and lefts on one row; each word 0.0075 per character wide, as the other tests build pages. */
    private static PageText row(Object... wordsAndLefts) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int i = 0; i < wordsAndLefts.length; i += 2) {
            String w = (String) wordsAndLefts[i];
            if (i > 0) text.append(' ');
            int start = text.length();
            text.append(w);
            spans.add(new TextSpan(start, text.length(), (Double) wordsAndLefts[i + 1], TOP, 0.0075 * w.length(), 0.012, 0.9));
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.85);
    }

    private static final Object[] AZ = {"Deposit", 0.088, "paid", 0.163, "by", 0.208, "card", 0.236, "5555", 0.283, "5555",
            0.322, "5555", 0.361, "4444", 0.400, "on", 0.449, "02/11/2026.", 0.479};

    private static double rightOfMerged(PageText page) {
        int start = page.text().indexOf("5555");
        int end = page.text().indexOf("4444") + 4;
        Candidate reader = new Candidate(EntityType.CREDIT_CARD_NUMBER, FindingLocation.withBounds(1, start, end,
                BoundingBox.of(0.283, TOP, 0.430 - 0.283, 0.012)), 0.9, new DetectorSource("own-label-rule", "1"),
                FindingOrigin.of(DetectionPath.TEXT, List.of()),
                FindingPlacement.automatic(FindingPlacement.Reader.OCR, FindingPlacement.Method.PATTERN,
                        FindingPlacement.How.READER_WORDS));
        Candidate vision = new Candidate(EntityType.CREDIT_CARD_NUMBER, FindingLocation.withBounds(1, 0, 0,
                BoundingBox.of(0.277, 0.744, 0.300, 0.016)), 0.75, new DetectorSource("vision", "v2"),
                FindingOrigin.of(DetectionPath.VISION, List.of()));
        List<Candidate> merged = VisionFindings.merge(List.of(reader), List.of(vision), Map.of(1, page));
        assertEquals(1, merged.size());
        BoundingBox b = merged.get(0).location().boundingBox();
        assertTrue(b.left() <= 0.283, "the card's first digit stays covered: " + b);
        return b.left() + b.width();
    }

    @Test
    void offTheVisionBoxRunsOverTheDateAsBefore() {
        assertTrue(rightOfMerged(row(AZ)) > 0.55);
    }

    @Test
    void onTheBoxEndsAtTheCardsLastWord() {
        VisionFindings.cardBoxTrim(true);
        double right = rightOfMerged(row(AZ));
        assertTrue(right >= 0.430 && right < 0.449, "covers the card, not 'on' or the date: " + right);
    }

    @Test
    void onAnotherLongNumberInTheCutPartKeepsTheWholeBox() {
        VisionFindings.cardBoxTrim(true);
        PageText page = row("Deposit", 0.088, "paid", 0.163, "by", 0.208, "card", 0.236, "5555", 0.283, "5555", 0.322,
                "5555", 0.361, "4444", 0.400, "or", 0.449, "411111111111", 0.465);
        assertTrue(rightOfMerged(page) > 0.55);
    }

    /** The merged box for a reader card on the words from {@code first} to {@code last} (text place and box). */
    private static BoundingBox merged(PageText page, String first, String last, double readerLeft, double readerRight) {
        int start = page.text().indexOf(first);
        int end = page.text().indexOf(last, start) + last.length();
        Candidate reader = new Candidate(EntityType.CREDIT_CARD_NUMBER, FindingLocation.withBounds(1, start, end,
                BoundingBox.of(readerLeft, TOP, readerRight - readerLeft, 0.012)), 0.9,
                new DetectorSource("own-label-rule", "1"), FindingOrigin.of(DetectionPath.TEXT, List.of()),
                FindingPlacement.automatic(FindingPlacement.Reader.OCR, FindingPlacement.Method.PATTERN,
                        FindingPlacement.How.READER_WORDS));
        Candidate vision = new Candidate(EntityType.CREDIT_CARD_NUMBER, FindingLocation.withBounds(1, 0, 0,
                BoundingBox.of(0.277, 0.744, 0.300, 0.016)), 0.75, new DetectorSource("vision", "v2"),
                FindingOrigin.of(DetectionPath.VISION, List.of()));
        List<Candidate> merged = VisionFindings.merge(List.of(reader), List.of(vision), Map.of(1, page));
        assertEquals(1, merged.size());
        return merged.get(0).location().boundingBox();
    }

    /** C's look: a last group OCR misread as letters ("S0l2") beside the reader's 16 digits is not cut away. */
    @Test
    void onAMisreadEndGroupKeepsTheWholeBox() {
        VisionFindings.cardBoxTrim(true);
        PageText page = row("card", 0.236, "5555", 0.283, "5555", 0.322, "5555", 0.361, "4444", 0.400, "S0l2", 0.439,
                "on", 0.488, "02/11/2026.", 0.510);
        BoundingBox b = merged(page, "5555", "4444", 0.283, 0.430);
        assertTrue(b.left() + b.width() >= 0.469, "the misread group stays covered: " + b);
    }

    /** The same on the left: a first group read "4lll" stays covered. */
    @Test
    void onAMisreadFirstGroupKeepsTheWholeBox() {
        VisionFindings.cardBoxTrim(true);
        PageText page = row("4lll", 0.283, "5555", 0.322, "5555", 0.361, "5555", 0.400, "4444", 0.439,
                "on", 0.478, "02/11/2026.", 0.500);
        BoundingBox b = merged(page, "5555", "4444", 0.322, 0.469);
        assertTrue(b.left() <= 0.283, "the misread group stays covered: " + b);
    }

    @Test
    void cardLikeWordsAreDigitsAndLookAlikesOnly() {
        assertTrue(VisionFindings.cardLikeWord("lll1"));
        assertTrue(VisionFindings.cardLikeWord("S0l2."));
        assertTrue(VisionFindings.cardLikeWord("4444-"));
        org.junit.jupiter.api.Assertions.assertFalse(VisionFindings.cardLikeWord("on"));
        org.junit.jupiter.api.Assertions.assertFalse(VisionFindings.cardLikeWord("02/11/2026."));
        org.junit.jupiter.api.Assertions.assertFalse(VisionFindings.cardLikeWord("Exp"));
        org.junit.jupiter.api.Assertions.assertFalse(VisionFindings.cardLikeWord("I"));
    }
}
