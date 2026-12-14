package com.securedoc.platform.infrastructure.intake.trigger;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Task 0304: the first sheet of an .xlsx as rows of text, read with the JDK's zip reader and the same safe XML reader
 * as XML trigger files (no DOCTYPE, no external entities). Only stored values are read: a formula is never worked out
 * (its stored result, if any, is taken as it is), nothing is run, and a workbook with macros is refused. Dates stored as
 * numbers become {@code yyyy-MM-dd} by the cell's style.
 *
 * <p>Limits: at most {@link #MAX_PARTS} parts; each part at most {@code limit} bytes once unpacked and all parts
 * together at most four times that (a zip bomb is refused); {@link TriggerTables#MAX_ROWS} rows and
 * {@link TriggerTables#MAX_COLUMNS} columns.</p>
 */
final class XlsxSheet {

    static final int MAX_PARTS = 50;

    private XlsxSheet() { }

    /** True when the bytes are a zip holding {@code xl/workbook.xml} (read no further than the entry names). */
    static boolean looksLikeXlsx(byte[] content) {
        if (content.length < 4 || content[0] != 'P' || content[1] != 'K' || content[2] != 3 || content[3] != 4) return false;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            int parts = 0;
            while ((entry = zip.getNextEntry()) != null && parts++ < MAX_PARTS) {
                if ("xl/workbook.xml".equals(entry.getName())) return true;
            }
        } catch (IOException | IllegalArgumentException notAZip) {
            return false;
        }
        return false;
    }

    /** The first sheet's rows; every row as long as its last value (empty cells as ""). */
    static List<List<String>> rows(byte[] content, int limit) {
        return rows(content, limit, TriggerTables.MAX_ROWS);
    }

    /** The same with another row limit (task 0308: a work list). */
    static List<List<String>> rows(byte[] content, int limit, int maxRows) {
        Map<String, byte[]> parts = parts(content, limit);
        if (parts.containsKey("xl/vbaproject.bin")) throw new TriggerTables.Unreadable("macros");
        byte[] types = parts.get("[content_types].xml");
        if (types != null && new String(types, java.nio.charset.StandardCharsets.UTF_8).toLowerCase(Locale.ROOT)
                .contains("macroenabled")) {
            throw new TriggerTables.Unreadable("macros");
        }
        Element workbook = xml(parts, "xl/workbook.xml");
        boolean date1904 = false;
        for (Element pr : all(workbook, "workbookPr")) date1904 = isTrue(pr.getAttribute("date1904"));
        List<Element> sheets = all(workbook, "sheet");
        if (sheets.isEmpty()) throw new TriggerTables.Unreadable("sheet");
        String firstId = attribute(sheets.get(0), "id");
        Map<String, String> targets = new HashMap<>();
        String shared = null, styles = null;
        if (parts.containsKey("xl/_rels/workbook.xml.rels")) {
            for (Element rel : all(xml(parts, "xl/_rels/workbook.xml.rels"), "Relationship")) {
                String target = target(rel.getAttribute("Target"));
                targets.put(rel.getAttribute("Id"), target);
                String type = rel.getAttribute("Type");
                if (type.endsWith("/sharedStrings")) shared = target;
                if (type.endsWith("/styles")) styles = target;
            }
        }
        String sheetPart = targets.getOrDefault(firstId, "xl/worksheets/sheet1.xml");
        List<String> strings = shared == null || !parts.containsKey(shared.toLowerCase(Locale.ROOT))
                ? List.of() : sharedStrings(xml(parts, shared));
        Set<Integer> dateStyles = styles == null || !parts.containsKey(styles.toLowerCase(Locale.ROOT))
                ? Set.of() : dateStyles(xml(parts, styles));
        return sheet(xml(parts, sheetPart), strings, dateStyles, date1904, maxRows);
    }

    private static Map<String, byte[]> parts(byte[] content, int limit) {
        Map<String, byte[]> parts = new HashMap<>();
        long total = 0;
        int count = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (++count > MAX_PARTS) throw new TriggerTables.Unreadable("parts");
                if (entry.isDirectory()) continue;
                String name = entry.getName().toLowerCase(Locale.ROOT);
                boolean wanted = name.endsWith(".xml") || name.endsWith(".rels") || name.equals("xl/vbaproject.bin");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                long size = 0;
                // Every part is unpacked under the limits, kept or not, so a bomb is refused, never skipped over.
                while ((read = zip.read(buffer)) > 0) {
                    size += read;
                    total += read;
                    if (size > limit || total > 4L * limit) throw new TriggerTables.Unreadable("part size");
                    if (wanted) out.write(buffer, 0, read);
                }
                if (wanted) parts.put(name, out.toByteArray());
            }
        } catch (IOException | IllegalArgumentException notAZip) {
            throw new TriggerTables.Unreadable("file");
        }
        if (count == 0) throw new TriggerTables.Unreadable("file");
        return parts;
    }

    private static String target(String target) {
        String t = target.startsWith("/") ? target.substring(1) : "xl/" + target;
        if (t.contains("..") || t.contains("\\")) throw new TriggerTables.Unreadable("part");
        return t;
    }

    private static Element xml(Map<String, byte[]> parts, String name) {
        byte[] part = parts.get(name.toLowerCase(Locale.ROOT));
        if (part == null) throw new TriggerTables.Unreadable("part");
        try (InputStream in = new ByteArrayInputStream(part)) {
            Document document = TriggerFileReader.safeBuilder().parse(in);
            return document.getDocumentElement();
        } catch (Exception unreadable) {
            throw new TriggerTables.Unreadable("part");
        }
    }

    private static List<String> sharedStrings(Element sst) {
        List<String> out = new ArrayList<>();
        for (Element si : children(sst, "si")) {
            StringBuilder text = new StringBuilder();
            collectText(si, text);
            out.add(text.toString());
        }
        return out;
    }

    /** The text of every {@code t} inside, phonetic runs ({@code rPh}) left out. */
    private static void collectText(Element element, StringBuilder text) {
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element e)) continue;
            String local = local(e);
            if (local.equals("rPh")) continue;
            if (local.equals("t")) text.append(e.getTextContent());
            else collectText(e, text);
        }
    }

    /** The cell styles (index in cellXfs) whose number format is a date. */
    private static Set<Integer> dateStyles(Element styleSheet) {
        Map<Integer, String> custom = new HashMap<>();
        for (Element fmt : all(styleSheet, "numFmt")) {
            try {
                custom.put(Integer.parseInt(fmt.getAttribute("numFmtId")), fmt.getAttribute("formatCode"));
            } catch (NumberFormatException ignored) { /* not a format */ }
        }
        Set<Integer> out = new java.util.HashSet<>();
        for (Element xfs : all(styleSheet, "cellXfs")) {
            int index = 0;
            for (Element xf : children(xfs, "xf")) {
                int id;
                try { id = Integer.parseInt(xf.getAttribute("numFmtId")); } catch (NumberFormatException none) { id = 0; }
                if ((id >= 14 && id <= 22) || (id >= 45 && id <= 47) || (custom.containsKey(id) && isDateFormat(custom.get(id)))) {
                    out.add(index);
                }
                index++;
            }
        }
        return out;
    }

    /** A format code with a day, month or year outside quotes and brackets. */
    static boolean isDateFormat(String code) {
        boolean quoted = false, bracket = false;
        for (char c : code.toCharArray()) {
            if (c == '"') quoted = !quoted;
            else if (!quoted && c == '[') bracket = true;
            else if (!quoted && c == ']') bracket = false;
            else if (!quoted && !bracket && "dmyDMY".indexOf(c) >= 0) return true;
        }
        return false;
    }

    private static List<List<String>> sheet(Element worksheet, List<String> strings, Set<Integer> dateStyles,
                                            boolean date1904, int maxRows) {
        List<List<String>> rows = new ArrayList<>();
        for (Element sheetData : all(worksheet, "sheetData")) {
            int rowNumber = 0;
            for (Element row : children(sheetData, "row")) {
                int r = number(row.getAttribute("r"), rowNumber + 1);
                if (r > maxRows + 1) throw new TriggerTables.Unreadable("rows");
                // A gap in row numbers is a run of empty rows: skipped, as blank lines are.
                rowNumber = r;
                List<String> cells = new ArrayList<>();
                int column = 0;
                for (Element c : children(row, "c")) {
                    int at = column(c.getAttribute("r"), column);
                    if (at >= TriggerTables.MAX_COLUMNS) throw new TriggerTables.Unreadable("columns");
                    while (cells.size() < at) cells.add("");
                    cells.add(value(c, strings, dateStyles, date1904));
                    column = at + 1;
                }
                while (!cells.isEmpty() && cells.get(cells.size() - 1).isEmpty()) cells.remove(cells.size() - 1);
                if (!cells.isEmpty()) rows.add(cells);
                if (rows.size() > maxRows) throw new TriggerTables.Unreadable("rows");
            }
        }
        return rows;
    }

    private static String value(Element c, List<String> strings, Set<Integer> dateStyles, boolean date1904) {
        String type = c.getAttribute("t");
        if ("inlineStr".equals(type)) {
            StringBuilder text = new StringBuilder();
            for (Element is : children(c, "is")) collectText(is, text);
            return text.toString();
        }
        String v = null;
        for (Element e : children(c, "v")) v = e.getTextContent();
        if (v == null || v.isEmpty()) return "";
        switch (type) {
            case "s" -> {
                int index = number(v, -1);
                if (index < 0 || index >= strings.size()) throw new TriggerTables.Unreadable("shared string");
                return strings.get(index);
            }
            case "b" -> { return "1".equals(v) ? "TRUE" : "FALSE"; }
            case "e" -> { return ""; }
            case "str" -> { return v; }
            default -> {
                BigDecimal n;
                try { n = new BigDecimal(v.strip()); } catch (NumberFormatException notANumber) { return v; }
                int style = number(c.getAttribute("s"), 0);
                if (dateStyles.contains(style)) return date(n, date1904);
                return n.stripTrailingZeros().toPlainString();
            }
        }
    }

    /** An Excel serial date: days since 1899-12-30 (1900 system) or 1904-01-01. */
    static String date(BigDecimal serial, boolean date1904) {
        if (serial.signum() < 0 || serial.compareTo(BigDecimal.valueOf(2_958_465)) > 0) {
            return serial.stripTrailingZeros().toPlainString();
        }
        LocalDate base = date1904 ? LocalDate.of(1904, 1, 1) : LocalDate.of(1899, 12, 30);
        long days = serial.longValue();
        BigDecimal fraction = serial.subtract(BigDecimal.valueOf(days));
        if (fraction.signum() == 0) return base.plusDays(days).toString();
        long seconds = fraction.multiply(BigDecimal.valueOf(86_400)).setScale(0, java.math.RoundingMode.HALF_UP).longValue();
        return LocalDateTime.of(base.plusDays(days), java.time.LocalTime.MIDNIGHT).plus(seconds, ChronoUnit.SECONDS)
                .toString();
    }

    private static int number(String text, int fallback) {
        try { return text == null || text.isEmpty() ? fallback : Integer.parseInt(text.strip()); }
        catch (NumberFormatException notANumber) { return fallback; }
    }

    /** A cell reference's column (A = 0), or the next column when there is none. */
    private static int column(String reference, int next) {
        if (reference == null || reference.isEmpty()) return next;
        int n = 0, i = 0;
        while (i < reference.length() && Character.isLetter(reference.charAt(i)) && i < 3) {
            n = n * 26 + (Character.toUpperCase(reference.charAt(i)) - 'A' + 1);
            i++;
        }
        return n == 0 ? next : n - 1;
    }

    private static boolean isTrue(String s) { return "1".equals(s) || "true".equalsIgnoreCase(s); }

    /** An attribute by its local name (the parser is not namespace aware: {@code r:id}). */
    private static String attribute(Element e, String local) {
        var attributes = e.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node a = attributes.item(i);
            String name = a.getNodeName();
            if (name.equals(local) || name.endsWith(":" + local)) return a.getNodeValue();
        }
        return "";
    }

    private static String local(Element e) {
        String name = e.getNodeName();
        int colon = name.indexOf(':');
        return colon < 0 ? name : name.substring(colon + 1);
    }

    private static List<Element> children(Element parent, String local) {
        List<Element> out = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element e && local(e).equals(local)) out.add(e);
        }
        return out;
    }

    /** Every element below (and including) this one with the local name, in document order. */
    private static List<Element> all(Element root, String local) {
        List<Element> out = new ArrayList<>();
        java.util.ArrayDeque<Element> stack = new java.util.ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            Element e = stack.pop();
            if (local(e).equals(local)) out.add(e);
            List<Element> kids = new ArrayList<>();
            for (Node child = e.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element k) kids.add(k);
            }
            for (int i = kids.size() - 1; i >= 0; i--) stack.push(kids.get(i));
        }
        return out;
    }
}
