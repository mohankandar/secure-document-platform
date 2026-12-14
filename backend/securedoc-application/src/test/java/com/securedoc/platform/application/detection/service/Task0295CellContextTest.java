package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.PageRegionsPort.TableCell;
import com.securedoc.platform.application.port.out.SensitiveDataDetectionPort.DetectedEntity;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Task 0295 (Source A): the confirm step with a layout model's table cells. Hold 5's shape (a value under its column's
 * "SSN" cell, the next field's label nearer on its row): held without cells, covered with them. The cells are asked
 * for once, for the pages with a held value only. Made-up page and value.
 */
class Task0295CellContextTest {

    private static final String SSN = "412-55-7531";
    private static final String[] LINES = {"SSN", SSN + "   Loan Number   00042"};

    /** Line n at top 0.05 + n x 0.03, character i at left 0.05 + i x 0.01. */
    private static PageText page(int number, String... lines) {
        String text = String.join("\n", lines);
        List<TextSpan> spans = new ArrayList<>();
        int lineStart = 0;
        for (int row = 0; row < lines.length; row++) {
            String line = lines[row];
            int i = 0;
            while (i < line.length()) {
                if (line.charAt(i) == ' ') { i++; continue; }
                int j = i;
                while (j < line.length() && line.charAt(j) != ' ') j++;
                spans.add(new TextSpan(lineStart + i, lineStart + j, 0.05 + i * 0.01, 0.05 + row * 0.03,
                        (j - i) * 0.01, 0.02, 0.9));
                i = j;
            }
            lineStart += line.length() + 1;
        }
        return new PageText(number, 1000, 1000, text, spans);
    }

    private static TableCell cell(int row, int col, int c0, int c1) {
        return new TableCell(0, row, col, 1, 1, false, false, 0.045 + c0 * 0.01, 0.045 + row * 0.03,
                (c1 - c0) * 0.01, 0.025);
    }

    private static final List<TableCell> CELLS = List.of(cell(0, 0, 0, 12), cell(0, 1, 13, 27), cell(0, 2, 28, 34),
            cell(1, 0, 0, 12), cell(1, 1, 13, 27), cell(1, 2, 28, 34));

    private static DetectedEntity held(int page, String reason) {
        int start = "SSN\n".length();
        return new DetectedEntity("SSN", page, start, start + SSN.length(), 0.6, "rules", "1", reason, null);
    }

    @Test
    @DisplayName("hold 5's shape: held without cells; with the value's column cell naming SSN, covered with its label")
    void cellsDecideHoldFive() {
        Map<Integer, PageText> pages = Map.of(1, page(1, LINES), 2, page(2, "Nothing held here"));
        DetectedEntity e = held(1, "OTHER_LABEL_CLAIMS");
        DetectedEntity without = SensitiveDataDetectionService.contextConfirmed(List.of(e), pages, p -> Map.of()).get(0);
        assertEquals("OTHER_LABEL_CLAIMS", without.reasonCode());
        List<Set<Integer>> asked = new ArrayList<>();
        DetectedEntity with = SensitiveDataDetectionService.contextConfirmed(List.of(e), pages, p -> {
            asked.add(p);
            return Map.of(1, CELLS);
        }).get(0);
        assertNull(with.reasonCode());
        assertEquals("SSN", with.labelWords());
        assertEquals(List.of(Set.of(1)), asked);
    }

    @Test
    @DisplayName("no held value of a reason the layer decides: the cells are never asked for, and nothing changes")
    void noHeldValueNoQuestion() {
        Map<Integer, PageText> pages = Map.of(1, page(1, LINES));
        DetectedEntity e = held(1, "UNREADABLE_AFTER_LABEL");
        List<DetectedEntity> out = SensitiveDataDetectionService.contextConfirmed(List.of(e), pages, p -> {
            throw new AssertionError("asked");
        });
        assertEquals(List.of(e), out);
    }
}
