package com.securedoc.platform.infrastructure.intake.trigger;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Task 0304: the small readers for trigger files without a path language: text, DELIMITED (RFC 4180), KEY_VALUE and
 * FIXED_WIDTH. Nothing is evaluated or unescaped beyond RFC 4180's doubled quote. A refusal names a line or a limit,
 * never a value.
 */
final class TriggerTables {

    /** At most this many lines or rows of values. */
    static final int MAX_ROWS = 1000;
    /** At most this many columns, keys or fields. */
    static final int MAX_COLUMNS = 200;

    private TriggerTables() { }

    /** Thrown for text that can't be read; the message names a line or a limit only. */
    static final class Unreadable extends RuntimeException {
        Unreadable(String at) { super(at, null, false, false); }
    }

    /** Text: UTF-8 (with or without its byte-order mark) or UTF-16 with its byte-order mark; anything else refused. */
    static String text(byte[] content) {
        int n = content.length;
        if (n >= 3 && (content[0] & 0xFF) == 0xEF && (content[1] & 0xFF) == 0xBB && (content[2] & 0xFF) == 0xBF) {
            return decode(StandardCharsets.UTF_8.newDecoder(), content, 3);
        }
        if (n >= 2 && (content[0] & 0xFF) == 0xFE && (content[1] & 0xFF) == 0xFF) {
            return decode(StandardCharsets.UTF_16BE.newDecoder(), content, 2);
        }
        if (n >= 2 && (content[0] & 0xFF) == 0xFF && (content[1] & 0xFF) == 0xFE) {
            return decode(StandardCharsets.UTF_16LE.newDecoder(), content, 2);
        }
        return decode(StandardCharsets.UTF_8.newDecoder(), content, 0);
    }

    private static String decode(CharsetDecoder decoder, byte[] content, int skip) {
        try {
            String text = decoder.onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content, skip, content.length - skip)).toString();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                // A control character other than tab and line ends: a binary file, not text.
                if (c < 0x20 && c != '\t' && c != '\n' && c != '\r' && c != '\f') throw new Unreadable("file");
            }
            return text;
        } catch (CharacterCodingException notText) {
            throw new Unreadable("file");
        }
    }

    /** The text's lines, line ends removed; blank lines at the end dropped. Over {@link #MAX_ROWS} refused. */
    static List<String> lines(String text) {
        return lines(text, MAX_ROWS);
    }

    /** The same with another row limit (task 0308: a work list). */
    static List<String> lines(String text, int maxRows) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == '\n') {
                String line = text.substring(start, i);
                if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                out.add(line);
                if (out.size() > maxRows + 1) throw new Unreadable("rows");
                start = i + 1;
            }
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isBlank()) out.remove(out.size() - 1);
        if (out.size() > maxRows) throw new Unreadable("rows");
        return out;
    }

    /**
     * DELIMITED rows (RFC 4180): a field in double quotes may hold the delimiter, a line end and a doubled quote. Blank
     * lines are skipped. Each row's cells are kept as they are (not trimmed).
     */
    static List<List<String>> delimited(String text, char delimiter) {
        return delimited(text, delimiter, MAX_ROWS);
    }

    /** The same with another row limit (task 0308: a work list). */
    static List<List<String>> delimited(String text, char delimiter, int maxRows) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false, cellStarted = false, afterQuote = false;
        int line = 1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else { quoted = false; afterQuote = true; }
                } else {
                    if (c == '\n') line++;
                    cell.append(c);
                }
                continue;
            }
            if (c == '"' && !cellStarted) { quoted = true; cellStarted = true; continue; }
            if (c == delimiter) {
                row.add(cell.toString());
                if (row.size() > MAX_COLUMNS) throw new Unreadable("columns");
                cell.setLength(0); cellStarted = false; afterQuote = false;
                continue;
            }
            if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') continue;
            if (c == '\n' || c == '\r') {
                endRow(rows, row, cell, cellStarted || !row.isEmpty(), maxRows);
                row = new ArrayList<>(); cell.setLength(0); cellStarted = false; afterQuote = false;
                line++;
                continue;
            }
            // Text after a closing quote, or a quote inside an unquoted field: not RFC 4180.
            if (afterQuote || c == '"') throw new Unreadable("line " + line);
            cell.append(c);
            cellStarted = true;
        }
        if (quoted) throw new Unreadable("line " + line);
        endRow(rows, row, cell, cellStarted || !row.isEmpty(), maxRows);
        return rows;
    }

    private static void endRow(List<List<String>> rows, List<String> row, StringBuilder cell, boolean any, int maxRows) {
        if (!any) return; // a blank line
        row.add(cell.toString());
        if (row.size() > MAX_COLUMNS) throw new Unreadable("columns");
        rows.add(row);
        if (rows.size() > maxRows) throw new Unreadable("rows");
    }

    /**
     * KEY_VALUE: {@code name=value} or {@code name: value}, one per line, whichever of {@code =} and {@code :} comes
     * first; {@code #} or {@code ;} at a line's start is a comment; blank lines skipped. A value runs to its line's
     * end, trimmed. A key may repeat (its values in order). Keys are compared ignoring case.
     */
    static Map<String, List<String>> keyValues(String text) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        Map<String, String> firstSpelling = new LinkedHashMap<>();
        int number = 0;
        for (String line : lines(text)) {
            number++;
            String t = line.strip();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith(";")) continue;
            int eq = t.indexOf('='), colon = t.indexOf(':');
            int at = eq < 0 ? colon : colon < 0 ? eq : Math.min(eq, colon);
            if (at <= 0) throw new Unreadable("line " + number);
            String key = t.substring(0, at).strip();
            if (key.isEmpty() || key.length() > 120) throw new Unreadable("line " + number);
            String spelled = firstSpelling.computeIfAbsent(key.toLowerCase(Locale.ROOT), k -> key);
            out.computeIfAbsent(spelled, k -> new ArrayList<>()).add(t.substring(at + 1).strip());
            if (out.size() > MAX_COLUMNS) throw new Unreadable("columns");
        }
        return out;
    }

    /** A key's values, the key's case ignored; empty when it is not there. */
    static List<String> valuesOf(Map<String, List<String>> keyValues, String key) {
        for (var e : keyValues.entrySet()) {
            if (e.getKey().equalsIgnoreCase(key.strip())) return e.getValue();
        }
        return List.of();
    }

    /** FIXED_WIDTH: characters from–to (1-based, both included) of a line, trimmed; past the line's end: empty. */
    static String characters(String line, int from, int to) {
        if (from > line.length()) return "";
        return line.substring(from - 1, Math.min(to, line.length())).strip();
    }
}
