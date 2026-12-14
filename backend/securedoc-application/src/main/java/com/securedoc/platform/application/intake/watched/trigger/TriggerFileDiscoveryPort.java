package com.securedoc.platform.application.intake.watched.trigger;

import java.util.List;

/**
 * Task 0304: lists what an example trigger file holds, so the admin picks fields instead of typing paths. The format is
 * found by content; free text, an empty or a binary file is a {@link TriggerFileRule.Format#MARKER}.
 *
 * <p>A found value is returned only when it does not look sensitive: neither its name (a word list) nor its shape (six
 * or more digits, a date, a card or account shape) suggests it. Otherwise only its shape is returned ("9 digits",
 * "a date", "text, 14 characters"). Never throws for the file's content.</p>
 */
public interface TriggerFileDiscoveryPort {

    /**
     * What the example held.
     *
     * @param format       the format found
     * @param layout       the layout found (delimiter, header) for the formats read as rows
     * @param rows         how many rows or lines of values (0 for JSON, XML and a marker)
     * @param fields       every field found, in file order, at most {@link #MAX_FIELDS}
     * @param filesPath    a suggested file list (a repeated item whose values end in .pdf), or null
     * @param fileNamePath within one item of {@code filesPath}, the file name's path, or null (the item itself)
     */
    record Discovery(TriggerFileRule.Format format, TriggerFileRule.Layout layout, int rows, List<FoundField> fields,
                     String filesPath, String fileNamePath) {
        public Discovery {
            fields = fields == null ? List.of() : List.copyOf(fields);
        }
        @Override public String toString() {
            return "Discovery[format=" + format + ", fields=" + fields.size() + "]";
        }
    }

    /**
     * One field found.
     *
     * @param name     the element, attribute, key or column name
     * @param path     its path for the rule, filled in by us
     * @param repeated true when it occurs more than once (a candidate file list)
     * @param sample   a value, cut at {@link #MAX_SAMPLE} characters, or null when it looks sensitive or is empty
     * @param shape    the value's shape ("9 digits", "a date", "text, 14 characters"), always given
     * @param group    JSON and XML: the path of the repeated list it is read within (its {@code path} is then from one
     *                 entry of that list, as the rule's {@code fileNamePath} is), or null
     */
    record FoundField(String name, String path, boolean repeated, String sample, String shape, String group) {
        @Override public String toString() { return "FoundField[" + path + "]"; }
    }

    int MAX_FIELDS = 200;
    int MAX_SAMPLE = 40;

    Discovery discover(byte[] example);
}
