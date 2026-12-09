package com.securedoc.platform.application.intake.migration;

import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Task 0308: reads an uploaded migration work list, one row per contract, in any format task 0304 reads by rows (CSV and
 * other delimited text, fixed width, XLSX) or by a repeated item (JSON, XML). The same reader and limits as a trigger
 * file: never throws for the file's content, and nothing read is logged.
 */
public interface WorkListReaderPort {

    /** The largest list read (the trigger file's limit, 1 MiB: some 30,000 contracts in CSV). */
    int MAX_LIST_BYTES = TriggerFileReaderPort.MAX_BYTES;
    /** At most this many rows in one list. */
    int MAX_ROWS = 50_000;

    Set<TriggerFileRule.Format> FORMATS = Set.of(TriggerFileRule.Format.DELIMITED, TriggerFileRule.Format.FIXED_WIDTH,
            TriggerFileRule.Format.XLSX, TriggerFileRule.Format.JSON, TriggerFileRule.Format.XML);

    /**
     * How a list is read.
     *
     * @param format       DELIMITED, FIXED_WIDTH, XLSX, JSON or XML
     * @param layout       the rows' layout (delimiter, header) for the formats read as rows
     * @param rowsPath     JSON and XML: the repeated item, one per contract (a JSON Pointer or an XPath); null otherwise
     * @param contractPath the contract number: a column (by header name, {@code column N}, {@code characters F-T}) or,
     *                     in JSON and XML, a path within one item
     * @param entityPath   the entity ID, the same way
     */
    record Format(TriggerFileRule.Format format, TriggerFileRule.Layout layout, String rowsPath, String contractPath,
                  String entityPath) {
        public Format {
            Objects.requireNonNull(format, "format");
            layout = layout == null ? TriggerFileRule.Layout.NONE : layout;
            rowsPath = blankToNull(rowsPath);
            contractPath = blankToNull(contractPath);
            entityPath = blankToNull(entityPath);
        }

        /** The reasons this format can't be used; empty when it can. Names settings only. */
        public List<String> problems() {
            List<String> out = new ArrayList<>();
            if (!FORMATS.contains(format)) out.add("format: CSV or other delimited text, fixed width, XLSX, JSON or XML");
            if (contractPath == null) out.add("contractNumber: where the contract number is");
            if (entityPath == null) out.add("entityId: where the entity ID is");
            boolean paths = format == TriggerFileRule.Format.JSON || format == TriggerFileRule.Format.XML;
            if (paths && rowsPath == null) out.add("rows: the repeated item, one per contract");
            if (format == TriggerFileRule.Format.DELIMITED && layout.delimiter() == null) out.add("delimiter: one character");
            for (String text : new String[] {rowsPath, contractPath, entityPath}) {
                if (text != null && text.length() > TriggerFileRule.MAX_TEXT) out.add("paths: at most " + TriggerFileRule.MAX_TEXT + " characters");
            }
            return out;
        }

        /** The same layout as a trigger-file rule, for the shared reader. */
        public TriggerFileRule asRule() {
            TriggerFileRule.Layout rows = new TriggerFileRule.Layout(layout.delimiter(), layout.header(),
                    TriggerFileRule.Rows.PER_DOCUMENT, layout.listSeparator());
            return new TriggerFileRule(format, "worklist", java.util.Map.of(), null, null, null, null, null,
                    java.util.Map.of(), null, java.util.Map.of(), null, null, rows, null);
        }

        private static String blankToNull(String text) { return text == null || text.isBlank() ? null : text.strip(); }
    }

    /** One row: its place in the file (1 first, the header not counted) and its two values, null when empty. */
    record Row(int number, String contractNumber, String entityId) {
        @Override public String toString() { return "Row[" + number + "]"; }
    }

    /** The rows, or where the list could not be read ({@code refusedAt} names a setting or "file"). */
    record Reading(List<Row> rows, String refusedAt) {
        public Reading {
            rows = rows == null ? List.of() : List.copyOf(rows);
        }

        public static Reading refused(String at) { return new Reading(List.of(), at == null ? "file" : at); }

        public boolean isRefused() { return refusedAt != null; }

        @Override public String toString() { return "Reading[rows=" + rows.size() + ", refusedAt=" + refusedAt + "]"; }
    }

    Reading read(Format format, byte[] content);
}
