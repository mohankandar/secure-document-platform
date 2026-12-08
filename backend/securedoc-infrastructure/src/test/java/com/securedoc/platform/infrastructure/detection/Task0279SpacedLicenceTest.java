package com.securedoc.platform.infrastructure.detection;

import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.PageInput;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Task 0279 (v6e-20 leak, 7 Dec): a driver's licence printed in digit groups with single spaces, under its own label, is
 * covered by the own-label rule ({@code securedoc.detection.own-label.spaced-licence}, default on); off, as before 0279.
 * Values made up.
 */
class Task0279SpacedLicenceTest {

    /**
     * The v6e-20 layout as read with word boxes: a table, "Buyer | DL No." over the buyer's name and the licence in
     * three groups, its column starting under "DL"; each row is {x, word} pairs.
     */
    private static final PageInput TABLE = page(
            new Object[]{0.10, "Retail", 0.20, "Installment", 0.34, "Contract"},
            new Object[]{0.10, "Buyer", 0.55, "DL", 0.60, "No."},
            new Object[]{0.10, "Jane", 0.16, "Q.", 0.20, "Sample", 0.55, "123", 0.60, "456", 0.65, "789"},
            new Object[]{0.10, "Address", 0.55, "Birthdate"});

    /** Rows of words at the given left edges, 0.04 apart in height: the page text and one span per word. */
    private static PageInput page(Object[]... rows) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (int r = 0; r < rows.length; r++) {
            if (r > 0) text.append('\n');
            for (int i = 0; i < rows[r].length; i += 2) {
                if (i > 0) text.append(' ');
                String word = (String) rows[r][i + 1];
                int start = text.length();
                text.append(word);
                spans.add(new TextSpan(start, text.length(), (Double) rows[r][i], 0.10 + 0.04 * r,
                        0.012 * word.length(), 0.018, 0.95));
            }
        }
        return new PageInput(1, text.toString(), spans);
    }

    private static String found(LocalRuleBasedDetectionAdapter rules, PageInput page, String kind) {
        String text = page.text();
        StringBuilder b = new StringBuilder();
        for (DetectedEntity e : rules.detect(List.of(page)).entities()) {
            if (!e.entityType().equals(kind)) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(text, e.startOffset(), e.endOffset()).append('@').append(e.confidence());
        }
        return b.toString();
    }

    private static String on(String text) {
        return on(new PageInput(1, text));
    }

    private static String on(PageInput page) {
        return found(new LocalRuleBasedDetectionAdapter(), page, "DRIVERS_LICENSE_NUMBER");
    }

    private static String off(String text) {
        return off(new PageInput(1, text));
    }

    private static String off(PageInput page) {
        LocalRuleBasedDetectionAdapter rules = new LocalRuleBasedDetectionAdapter();
        rules.spacedLicence(false);
        return found(rules, page, "DRIVERS_LICENSE_NUMBER");
    }

    @Test
    @DisplayName("on: the v6e-20 table's spaced licence under 'DL No.' is covered; off: not found, as before 0279")
    void theLeakedTable() {
        assertEquals("123 456 789@0.95", on(TABLE));
        assertEquals("", off(TABLE));
    }

    @Test
    @DisplayName("on: a spaced licence after its label on the same row, with or without letters first")
    void onItsRow() {
        assertEquals("123 456 789@0.95", on("Driver's License No. 123 456 789"));
        assertEquals("D12 345 678@0.95", on("DL # D12 345 678 State CA"));
        assertEquals("", off("Driver's License No. 123 456 789"));
    }

    @Test
    @DisplayName("an unbroken licence is found in both positions (the old path is unchanged)")
    void unbrokenUnchanged() {
        assertEquals("D1234567@0.95", on("DL No. D1234567"));
        assertEquals("D1234567@0.95", off("DL No. D1234567"));
    }

    @Test
    @DisplayName("never a licence: spaced groups without a licence label, or with the shape of a phone, SSN or date")
    void notALicence() {
        assertEquals("", on("Amount financed 123 456 789"), "no licence label");
        assertEquals("", on("Stock # 123 456 789"), "another label");
        assertEquals("", on("DL No. 555 123 4567"), "a phone's 3-3-4 shape");
        assertEquals("", on("DL No. 123 45 6789"), "an SSN's 3-2-4 shape");
        assertEquals("", on("DL No. 04 05 1961"), "a date's shape");
    }

    @Test
    @DisplayName("a table: a spaced number in the next column (phone) is never taken as the licence or joined to it")
    void nextColumnNeverOverCovered() {
        PageInput table = page(
                new Object[]{0.10, "Buyer", 0.45, "DL", 0.50, "No.", 0.75, "Phone"},
                new Object[]{0.10, "Jane", 0.16, "Sample", 0.45, "123", 0.50, "456", 0.55, "789", 0.75, "555", 0.80,
                        "123", 0.85, "4567"});
        // The two columns' groups run together in the page text: nothing is a licence (none over-covered; this
        // layout stays with the AI, as before 0279).
        assertEquals("", on(table));
        assertEquals("", off(table));
    }

    @Test
    @DisplayName("never part of a longer run of groups (a table row of numbers): all of it or nothing")
    void notPartOfALongerRun() {
        assertEquals("", on("DL No. 12 34 56 78 90 12"));
        assertEquals("", on("DL No. Amount\n123 456 789 100 250"), "the licence and the next column's number run together");
    }
}
