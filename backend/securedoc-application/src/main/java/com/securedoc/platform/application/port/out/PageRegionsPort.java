package com.securedoc.platform.application.port.out;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0295 (Source A; owner 9 Dec 08:50): the table cells of a document's pages, from a layout model (Docling's layout
 * model and TableFormer, in the reading service). Boxes, rows, columns and header flags only: never text. The context
 * layer puts the reader's own words into the cells.
 *
 * <p>Only context: a page without an answer (no table, the service down, an error) is absent from the map, and the
 * layer then reads the page's lines as it does without this source. Never throws.
 */
public interface PageRegionsPort {

    /** The cells of {@code pages} (1-based) of the PDF; pages with no table or no answer are absent. */
    Map<Integer, List<TableCell>> tableCells(InputStream pdf, Set<Integer> pages);

    /**
     * One table cell. Coordinates are page fractions with a top-left origin, as {@link TextExtractionPort.TextSpan}'s.
     *
     * @param table        the table's index on its page
     * @param row          the first row the cell spans (0 at the top)
     * @param col          the first column it spans (0 at the left)
     * @param rowSpan      rows it spans, at least 1
     * @param colSpan      columns it spans, at least 1
     * @param columnHeader the cell heads its column(s)
     * @param rowHeader    the cell heads its row(s)
     */
    record TableCell(int table, int row, int col, int rowSpan, int colSpan, boolean columnHeader, boolean rowHeader,
                     double left, double top, double width, double height) {
        public TableCell {
            if (row < 0 || col < 0 || rowSpan < 1 || colSpan < 1) {
                throw new IllegalArgumentException("Invalid cell position");
            }
            if (!(width > 0) || !(height > 0)) throw new IllegalArgumentException("A cell needs an area");
        }

        /** The cell holds the point. */
        public boolean holds(double x, double y) {
            return x >= left && x <= left + width && y >= top && y <= top + height;
        }

        /** The cell spans column {@code c}. */
        public boolean spansColumn(int c) {
            return c >= col && c < col + colSpan;
        }

        /** The cell spans row {@code r}. */
        public boolean spansRow(int r) {
            return r >= row && r < row + rowSpan;
        }
    }
}
