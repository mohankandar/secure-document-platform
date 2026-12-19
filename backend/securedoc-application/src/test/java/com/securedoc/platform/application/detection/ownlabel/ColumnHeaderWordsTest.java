package com.securedoc.platform.application.detection.ownlabel;

import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.domain.finding.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A word that names a kind only as a column's header ("Score" over credit scores) labels the values under it, rows
 * apart, with the column-header-words switch on; off, the column reads as before. Made-up values and general layouts.
 */
class ColumnHeaderWordsTest {

    private record Cell(double top, double left, String words) {
    }

    /**
     * Each test starts with the switch off and turns it on itself; afterwards it is back at the app's default.
     * Score by its bureau is held off here (M1 batch 5 turned it on by default): these pages are credit reports, and
     * that rule labels a score on a bureau's row by itself; ScoreByItsBureauTest covers it.
     */
    @BeforeEach
    void startOff() {
        OwnLabelRule.columnHeaderWords(false);
        OwnLabelRule.scoreByItsBureau(false);
    }

    @AfterEach
    void switchOff() {
        OwnLabelRule.columnHeaderWords(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.COLUMN_HEADER_WORDS_DEFAULT));
        OwnLabelRule.scoreByItsBureau(Boolean.parseBoolean(com.securedoc.platform.application.settings.DetectionSettings.SCORE_BY_ITS_BUREAU_DEFAULT));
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

    /** A credit report's table: a header row, then per bureau its name row, the score under it, the phone under that. */
    private static List<Cell> scoreTable(String header) {
        List<Cell> cells = new ArrayList<>(List.of(new Cell(0.15, 0.06, "Bureau"), new Cell(0.15, 0.30, "Model"),
                new Cell(0.15, 0.53, header)));
        String[][] rows = {{"Bureau A", "FICO 2", "712", "1-800-555-0101"}, {"Bureau B", "FICO 2", "698", "1-800-555-0102"}};
        double y = 0.18;
        for (String[] r : rows) {
            cells.add(new Cell(y, 0.06, r[0]));
            cells.add(new Cell(y, 0.30, r[1]));
            cells.add(new Cell(y + 0.018, 0.53, r[2]));
            cells.add(new Cell(y + 0.036, 0.53, r[3]));
            y += 0.063;
        }
        return cells;
    }

    private static Evidence evidence(EntityType kind, PageText page, String value) {
        int at = page.text().indexOf(value);
        return OwnLabelRule.evidence(kind, ValueShape.VALID, PageWords.fromPageText(page),
                ValuePlace.ofText(at, at + value.length()), false);
    }

    @Test
    void offAColumnHeaderedOnlyByAHeaderWordLabelsNoValue() {
        PageText page = page(scoreTable("Score / Phone"));
        assertNull(evidence(EntityType.CREDIT_SCORE, page, "712").ownLabel());
        assertNull(evidence(EntityType.CREDIT_SCORE, page, "698").ownLabel());
    }

    @Test
    void onTheHeaderWordLabelsEveryValueUnderItRowsApart() {
        OwnLabelRule.columnHeaderWords(true);
        PageText page = page(scoreTable("Score / Phone"));
        for (String value : List.of("712", "698")) {
            Evidence e = evidence(EntityType.CREDIT_SCORE, page, value);
            assertNotNull(e.ownLabel(), value);
            assertEquals(LabelPlace.COLUMN_HEADER, e.ownLabel().place(), value);
            assertEquals(EntityType.CREDIT_SCORE, e.ownLabel().kind(), value);
        }
    }

    @Test
    void onAFullLabelInTheHeaderStillLabelsAsBefore() {
        OwnLabelRule.columnHeaderWords(true);
        PageText page = page(scoreTable("Credit Score / Phone"));
        Evidence e = evidence(EntityType.CREDIT_SCORE, page, "698");
        assertEquals("Credit Score", e.ownLabel().words());
        assertEquals(LabelPlace.COLUMN_HEADER, e.ownLabel().place());
    }

    @Test
    void onTheHeaderWordDirectlyAboveTheValueLabelsItAsTheLineAbove() {
        OwnLabelRule.columnHeaderWords(true);
        PageText page = page(List.of(new Cell(0.15, 0.06, "Bureau"), new Cell(0.15, 0.53, "Score"),
                new Cell(0.17, 0.06, "Bureau A"), new Cell(0.17, 0.53, "712")));
        assertEquals(LabelPlace.LINE_ABOVE, evidence(EntityType.CREDIT_SCORE, page, "712").ownLabel().place());
    }

    @Test
    void onTheHeaderWordInsideRunningTextFurtherUpHeadsNoColumn() {
        OwnLabelRule.columnHeaderWords(true);
        PageText page = page(List.of(
                new Cell(0.12, 0.408, "We reviewed the score your lender sent and the notes"),
                new Cell(0.15, 0.06, "Bureau A"), new Cell(0.17, 0.53, "712")));
        assertNull(evidence(EntityType.CREDIT_SCORE, page, "712").ownLabel());
    }

    @Test
    void onACellWithADigitIsAValueNotAHeader() {
        OwnLabelRule.columnHeaderWords(true);
        PageText page = page(List.of(new Cell(0.15, 0.06, "Bureau"), new Cell(0.15, 0.53, "Score 2"),
                new Cell(0.17, 0.06, "Bureau A"), new Cell(0.17, 0.53, "712")));
        assertNull(evidence(EntityType.CREDIT_SCORE, page, "712").ownLabel());
    }

    @Test
    void onTheWalkUpStopsAtTheNextHeaderOfWords() {
        OwnLabelRule.columnHeaderWords(true);
        List<Cell> cells = new ArrayList<>(scoreTable("Score / Phone"));
        cells.add(new Cell(0.30, 0.06, "Branch"));
        cells.add(new Cell(0.30, 0.53, "Remarks"));
        cells.add(new Cell(0.32, 0.06, "North"));
        cells.add(new Cell(0.32, 0.53, "745"));
        PageText page = page(cells);
        assertNull(evidence(EntityType.CREDIT_SCORE, page, "745").ownLabel());
    }

    @Test
    void onAValueOfAnotherKindUnderTheHeaderWordReadsAsWithTheSwitchOff() {
        List<Cell> cells = List.of(new Cell(0.15, 0.06, "Name"), new Cell(0.15, 0.53, "Score"),
                new Cell(0.17, 0.06, "Jane Sample"), new Cell(0.19, 0.53, "04/05/1961"));
        Evidence off = evidence(EntityType.DATE_OF_BIRTH, page(cells), "04/05/1961");
        OwnLabelRule.columnHeaderWords(true);
        Evidence on = evidence(EntityType.DATE_OF_BIRTH, page(cells), "04/05/1961");
        assertEquals(off, on);
    }
}
