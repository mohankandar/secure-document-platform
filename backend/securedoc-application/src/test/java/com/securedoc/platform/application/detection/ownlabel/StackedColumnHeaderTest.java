package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.settings.DetectionSettings;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A table whose cells hold two lines each: the header reads "Score" over "Phone", and every row reads its score on its
 * first line and its phone on its second. Line k of a row goes with line k of the header, so a score takes "Score" as its
 * label, not the "Phone" right above it. Made-up credit report, made-up values.
 */
class StackedColumnHeaderTest {

    private record Cell(double top, double left, String words) {
    }

    @BeforeEach
    void startOff() {
        OwnLabelRule.stackedColumnHeader(false);
    }

    @AfterEach
    void backToDefault() {
        OwnLabelRule.stackedColumnHeader(Boolean.parseBoolean(DetectionSettings.STACKED_COLUMN_HEADER_DEFAULT));
    }

    private static PageText page(List<Cell> cells) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        double lastTop = -1;
        for (Cell c : cells) {
            if (lastTop >= 0) text.append(c.top() == lastTop ? " " : "\n");
            lastTop = c.top();
            double x = c.left();
            boolean first = true;
            for (String w : c.words().split(" ")) {
                if (!first) text.append(' ');
                first = false;
                int start = text.length();
                text.append(w);
                double width = 0.008 * w.length();
                spans.add(new TextSpan(start, text.length(), x, c.top(), width, 0.012, 0.95));
                x += width + 0.006;
            }
        }
        return new PageText(1, 612, 792, text.toString(), spans, ExtractionSource.OCR, 0.95);
    }

    /** Header "Bureau / Model" and "Score / Phone", two lines; each bureau: name and score, then model and phone. */
    private static List<Cell> stackedTable(String upper, String lower) {
        List<Cell> cells = new ArrayList<>(List.of(new Cell(0.15, 0.06, "Bureau"), new Cell(0.15, 0.53, upper),
                new Cell(0.168, 0.06, "Model"), new Cell(0.168, 0.53, lower)));
        String[][] rows = {{"Bureau A", "712", "FICO 2", "1-800-555-0101"}, {"Bureau B", "698", "FICO 4", "1-800-555-0102"},
                {"Bureau C", "705", "FICO 5", "1-800-555-0103"}};
        double y = 0.19;
        for (String[] r : rows) {
            cells.add(new Cell(y, 0.06, r[0]));
            cells.add(new Cell(y, 0.53, r[1]));
            cells.add(new Cell(y + 0.018, 0.06, r[2]));
            cells.add(new Cell(y + 0.018, 0.53, r[3]));
            y += 0.04;
        }
        return cells;
    }

    private static Evidence evidence(EntityType kind, PageText page, String value) {
        int at = page.text().indexOf(value);
        return OwnLabelRule.evidence(kind, ValueShape.VALID, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + value.length()), false);
    }

    @Test
    void offTheLowerHeaderLineClaimsTheScoresAsBefore() {
        PageText page = page(stackedTable("Score", "Phone"));
        Evidence e = evidence(EntityType.CREDIT_SCORE, page, "712");
        assertEquals(null, e.ownLabel());
        assertNotNull(e.otherLabel());
    }

    @Test
    void everyScoreOnARowsFirstLineTakesTheHeadersFirstLine() {
        OwnLabelRule.stackedColumnHeader(true);
        PageText page = page(stackedTable("Score", "Phone"));
        for (String value : List.of("712", "698", "705")) {
            Evidence e = evidence(EntityType.CREDIT_SCORE, page, value);
            assertNotNull(e.ownLabel(), value);
            assertEquals(EntityType.CREDIT_SCORE, e.ownLabel().kind(), value);
            assertEquals("Score", e.ownLabel().words(), value);
        }
    }

    @Test
    void aFullLabelOnTheUpperHeaderLineLabelsTheScoresToo() {
        OwnLabelRule.stackedColumnHeader(true);
        PageText page = page(stackedTable("Credit Score", "Phone"));
        assertEquals("Credit Score", evidence(EntityType.CREDIT_SCORE, page, "698").ownLabel().words());
    }

    @Test
    void aValueOnARowsSecondLineIsNotGivenTheUpperHeader() {
        // The phone on a row's second line reads as before, on or off: the upper header line never reaches it.
        PageText page = page(stackedTable("Score", "Phone"));
        Evidence off = evidence(EntityType.CREDIT_SCORE, page, "1-800-555-0102");
        OwnLabelRule.stackedColumnHeader(true);
        Evidence on = evidence(EntityType.CREDIT_SCORE, page, "1-800-555-0102");
        assertEquals(off.ownLabel(), on.ownLabel());
        assertEquals(off.otherLabel(), on.otherLabel());
    }

    @Test
    void aTitleAboveASingleLineHeaderIsNoUpperHeaderLine() {
        // "Score" stands alone above a one-line table header: it is a title, not the header's first line.
        OwnLabelRule.stackedColumnHeader(true);
        PageText page = page(List.of(new Cell(0.12, 0.53, "Score"),
                new Cell(0.15, 0.06, "Name"), new Cell(0.15, 0.53, "Phone"),
                new Cell(0.17, 0.06, "Dana Whitfield"), new Cell(0.17, 0.53, "712")));
        Evidence e = evidence(EntityType.CREDIT_SCORE, page, "712");
        assertEquals(null, e.ownLabel());
    }

    @Test
    void theUpperHeaderLineMustNameTheValuesKind() {
        OwnLabelRule.stackedColumnHeader(true);
        PageText page = page(stackedTable("Branch", "Phone"));
        Evidence e = evidence(EntityType.CREDIT_SCORE, page, "712");
        assertEquals(null, e.ownLabel());
        assertNotEquals(null, e.otherLabel());
    }
}
