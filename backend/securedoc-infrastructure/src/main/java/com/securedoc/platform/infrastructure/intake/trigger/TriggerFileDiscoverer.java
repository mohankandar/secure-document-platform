package com.securedoc.platform.infrastructure.intake.trigger;

import com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Format;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Layout;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule.Rows;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Task 0304: "Start from an example". Finds an example trigger file's format by its content and lists every field it
 * holds with the path the rule needs, so nobody types a path. Read with the same readers and limits as a real trigger
 * file; nothing is stored or logged. A value is returned only when neither its name nor its shape looks sensitive
 * ({@link #shown}); otherwise only its shape.
 */
@Component
public class TriggerFileDiscoverer implements TriggerFileDiscoveryPort {

    private final ObjectMapper json = JsonMapper.builderWithJackson2Defaults().build();

    @Override
    public Discovery discover(byte[] example) {
        if (example == null || example.length == 0 || example.length > TriggerFileReaderPort.MAX_BYTES) return marker();
        try {
            if (XlsxSheet.looksLikeXlsx(example)) {
                return rows(Format.XLSX, null, XlsxSheet.rows(example, TriggerFileReaderPort.MAX_BYTES));
            }
            String text = TriggerTables.text(example);
            String start = text.stripLeading();
            if (start.startsWith("<")) return xml(example);
            if (start.startsWith("{") || start.startsWith("[")) return json(example);
            List<String> lines = TriggerTables.lines(text);
            if (keyValue(lines)) return keyValues(text);
            Discovery delimited = delimited(text, lines);
            if (delimited != null) return delimited;
            Discovery fixed = fixedWidth(lines);
            if (fixed != null) return fixed;
        } catch (TriggerTables.Unreadable | Unusable notStructured) {
            return marker();
        }
        // Free text with no structure: its arrival is the trigger (owner 08:25).
        return marker();
    }

    private static Discovery marker() {
        return new Discovery(Format.MARKER, Layout.NONE, 0, List.of(), null, null);
    }

    /** The file looked like one format but is not readable as it: a marker. */
    private static final class Unusable extends RuntimeException {
        Unusable() { super(null, null, false, false); }
    }

    // ---- what may be shown ----

    /** Words in a field's name that hint at a sensitive kind (task 0304 Q4; kept in one place). */
    static final List<String> SENSITIVE_WORDS = List.of("ssn", "social", "tax", "tin", "itin", "ein", "dob", "birth",
            "card", "pan", "cvv", "cvc", "account", "acct", "routing", "aba", "iban", "swift", "bic", "passport",
            "licence", "license", "nationalid", "idnumber", "pin", "password", "secret", "salary", "income", "phone",
            "email", "mail", "address");

    private static final Pattern DATE = Pattern.compile(
            "(\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4})([ T].*)?");

    /** True when a name hints at a sensitive kind: a short word must be a whole word, a long one may be inside. */
    static boolean sensitiveName(String name) {
        String lower = name == null ? "" : name.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT);
        String joined = lower.replaceAll("[^a-z0-9]", "");
        List<String> words = List.of(lower.split("[^a-z0-9]+"));
        for (String w : SENSITIVE_WORDS) {
            if (w.length() <= 4 ? words.contains(w) : joined.contains(w)) return true;
        }
        return false;
    }

    /** A value's shape, never the value: "9 digits", "a date", "text, 14 characters", "empty". */
    static String shape(String value) {
        if (value == null || value.isBlank()) return "empty";
        String v = value.strip();
        if (DATE.matcher(v).matches()) return "a date";
        String digits = v.replaceAll("[\\s\\-./]", "");
        if (!digits.isEmpty() && digits.chars().allMatch(Character::isDigit)) return digits.length() + " digits";
        return "text, " + v.length() + " characters";
    }

    /**
     * The value to show, or null. Hidden when the name hints at a sensitive kind, or the value holds six or more digits
     * (an SSN, a card, an account or a long number of any kind), looks like a date, or holds an {@code @}. Stricter than
     * the screen needs on purpose: the admin picks by name, and the shape is always shown.
     */
    static String shown(String name, String value) {
        if (value == null || value.isBlank() || sensitiveName(name)) return null;
        String v = value.strip();
        long digits = v.chars().filter(Character::isDigit).count();
        if (digits >= 6 || DATE.matcher(v).matches() || v.contains("@")) return null;
        return v.length() > MAX_SAMPLE ? v.substring(0, MAX_SAMPLE) + "…" : v;
    }

    private static FoundField field(String name, String path, boolean repeated, String value, String group) {
        return new FoundField(name, path, repeated, shown(name, value), shape(value), group);
    }

    private static boolean pdf(String value) {
        return value != null && value.strip().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    // ---- JSON ----

    private Discovery json(byte[] example) {
        JsonNode root;
        try {
            root = json.readTree(example);
        } catch (RuntimeException unreadable) {
            throw new Unusable();
        }
        if (root == null || !(root.isObject() || root.isArray())) throw new Unusable();
        Map<String, Found> found = new LinkedHashMap<>();
        walkJson(root, "", null, found);
        return paths(Format.JSON, found);
    }

    /** One path's occurrences while walking. {@code group}: the nearest repeated list above it, or null. */
    private static final class Found {
        final String name, path, group;
        int count;
        String first;
        boolean anyPdf, allPdf = true, isGroup;
        Found(String name, String path, String group) { this.name = name; this.path = path; this.group = group; }
        void add(String value) {
            count++;
            if (first == null && value != null && !value.isBlank()) first = value;
            if (pdf(value)) anyPdf = true; else allPdf = false;
        }
    }

    /** {@code at}: the pointer from the current group (or the root); {@code group}: the group's own pointer, or null. */
    private static void walkJson(JsonNode node, String at, String group, Map<String, Found> found) {
        if (found.size() >= MAX_FIELDS) return;
        if (node.isObject()) {
            for (var entry : node.properties()) {
                String key = entry.getKey();
                walkJson(entry.getValue(), at + "/" + key.replace("~", "~0").replace("/", "~1"), group, found);
            }
        } else if (node.isArray()) {
            String path = group == null ? at : group + at;
            boolean scalars = true;
            for (JsonNode item : node) scalars &= !item.isContainer();
            String name = name(at);
            if (scalars) {
                // A list of values: one repeated field (a file list when the values are PDFs).
                Found f = found.computeIfAbsent(key(group, at), k -> new Found(name, at, group));
                for (JsonNode item : node) f.add(item.isNull() ? null : text(item));
                if (node.size() > 1) f.count = Math.max(f.count, 2);
            } else {
                Found g = found.computeIfAbsent(key(group, at), k -> new Found(name, at, group));
                g.isGroup = true;
                g.count = Math.max(g.count, node.size());
                for (JsonNode item : node) walkJson(item, "", path, found);
            }
        } else if (!node.isNull()) {
            String name = name(at);
            found.computeIfAbsent(key(group, at), k -> new Found(name, at.isEmpty() ? "" : at, group)).add(text(node));
        }
    }

    private static String key(String group, String at) { return (group == null ? "" : group + "|") + at; }

    private static String name(String pointer) {
        int slash = pointer.lastIndexOf('/');
        return (slash < 0 ? pointer : pointer.substring(slash + 1)).replace("~1", "/").replace("~0", "~");
    }

    private static String text(JsonNode node) { return node.isString() ? node.stringValue() : node.toString(); }

    /** JSON or XML: every path found, and a file list suggested from a repeated item of PDF names. */
    private static Discovery paths(Format format, Map<String, Found> found) {
        List<FoundField> fields = new ArrayList<>();
        String filesPath = null, fileNamePath = null;
        for (Found f : found.values()) {
            if (fields.size() >= MAX_FIELDS) break;
            if (f.isGroup) {
                fields.add(new FoundField(f.name, f.path, true, null, "a list of " + f.count + " entries", f.group));
                continue;
            }
            boolean repeated = f.count > 1 || f.group != null;
            fields.add(field(f.name, f.path, repeated, f.first, f.group));
            if (filesPath == null && f.anyPdf && f.allPdf) {
                if (f.group != null) { filesPath = f.group; fileNamePath = f.path; }
                else if (f.count > 1 || format == Format.JSON) { filesPath = f.path; }
            }
        }
        return new Discovery(format, Layout.NONE, 0, fields, filesPath, fileNamePath);
    }

    // ---- XML ----

    private static Discovery xml(byte[] example) {
        Document document;
        try {
            document = TriggerFileReader.safeBuilder().parse(new ByteArrayInputStream(example));
        } catch (Exception unreadable) {
            throw new Unusable();
        }
        Element root = document.getDocumentElement();
        // First pass: how often each element path occurs, to find the repeated ones.
        Map<String, Integer> counts = new LinkedHashMap<>();
        count(root, "/" + root.getNodeName(), counts);
        Map<String, Found> found = new LinkedHashMap<>();
        walkXml(root, "/" + root.getNodeName(), null, counts, found);
        return paths(Format.XML, found);
    }

    private static void count(Element e, String path, Map<String, Integer> counts) {
        counts.merge(path, 1, Integer::sum);
        for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element child) count(child, path + "/" + child.getNodeName(), counts);
        }
    }

    /** {@code group}: the absolute path of the nearest repeated element with children above, or null. */
    private static void walkXml(Element e, String path, String group, Map<String, Integer> counts,
                                Map<String, Found> found) {
        if (found.size() >= MAX_FIELDS) return;
        boolean children = false;
        for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) children |= c instanceof Element;
        boolean repeated = counts.getOrDefault(path, 1) > 1;
        String within = group;
        if (children && repeated) {
            // A repeated element with children: a group (a candidate file list); its children are read within it.
            String rel = relative(group, path);
            Found g = found.computeIfAbsent(key(group, rel), k -> new Found(e.getNodeName(), rel, group));
            g.isGroup = true;
            g.count = counts.get(path);
            within = path;
        }
        final String here = within;
        var attributes = e.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node a = attributes.item(i);
            if (a.getNodeName().startsWith("xmlns")) continue;
            String rel = relative(here, path + "/@" + a.getNodeName());
            found.computeIfAbsent(key(here, rel), k -> new Found(a.getNodeName(), rel, here)).add(a.getNodeValue());
        }
        if (!children) {
            String rel = relative(here, path);
            Found f = found.computeIfAbsent(key(here, rel), k -> new Found(e.getNodeName(), rel, here));
            f.add(e.getTextContent());
            return;
        }
        for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element child) walkXml(child, path + "/" + child.getNodeName(), here, counts, found);
        }
    }

    /** An XPath from the group's element (or absolute when there is no group); "." for the group itself. */
    private static String relative(String group, String path) {
        if (group == null) return path;
        if (path.equals(group)) return ".";
        return path.substring(group.length() + 1);
    }

    // ---- KEY_VALUE ----

    private static final Pattern KEY_LINE = Pattern.compile("\\s*[A-Za-z_][A-Za-z0-9_ .\\-]{0,63}\\s*[=:].*");

    private static boolean keyValue(List<String> lines) {
        int seen = 0;
        for (String line : lines) {
            String t = line.strip();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith(";")) continue;
            if (!KEY_LINE.matcher(line).matches()) return false;
            seen++;
        }
        return seen > 0;
    }

    private static Discovery keyValues(String text) {
        Map<String, List<String>> kv = TriggerTables.keyValues(text);
        List<FoundField> fields = new ArrayList<>();
        String filesPath = null;
        for (var e : kv.entrySet()) {
            if (fields.size() >= MAX_FIELDS) break;
            List<String> values = e.getValue();
            String first = values.stream().filter(v -> !v.isBlank()).findFirst().orElse(null);
            fields.add(field(e.getKey(), e.getKey(), values.size() > 1, first, null));
            if (filesPath == null && values.stream().allMatch(v -> splitPdfs(v))) filesPath = e.getKey();
        }
        return new Discovery(Format.KEY_VALUE, Layout.NONE, 0, fields, filesPath, null);
    }

    /** A value that is one PDF name or several separated by {@code ;}. */
    private static boolean splitPdfs(String value) {
        if (value == null || value.isBlank()) return false;
        for (String part : value.split(";")) {
            if (!part.isBlank() && !pdf(part)) return false;
        }
        return true;
    }

    // ---- DELIMITED ----

    private static final char[] DELIMITERS = {',', ';', '\t', '|'};

    /**
     * The delimiter that cuts every line (two lines or more) into the same number (two or more) of cells, the most
     * cells winning. A one-line table is found as a marker; the admin can still choose DELIMITED.
     */
    private static Discovery delimited(String text, List<String> lines) {
        char best = 0;
        int bestColumns = 1;
        List<List<String>> bestRows = null;
        for (char d : DELIMITERS) {
            List<List<String>> rows;
            try {
                rows = TriggerTables.delimited(text, d);
            } catch (TriggerTables.Unreadable notThis) {
                continue;
            }
            // One line of text with a comma is a sentence more often than a table: two lines at least.
            if (rows.size() < 2) continue;
            int columns = rows.get(0).size();
            if (columns < 2 || rows.stream().anyMatch(r -> r.size() != columns)) continue;
            if (columns > bestColumns) { best = d; bestColumns = columns; bestRows = rows; }
        }
        if (bestRows == null) return null;
        return rows(Format.DELIMITED, best == '\t' ? "\t" : String.valueOf(best), bestRows);
    }

    /**
     * DELIMITED or XLSX: a header when the first row holds only names and rows follow; its names become the paths,
     * else {@code column N} (XLSX {@code column C}). The rows' shape: one row per document when
     * a column holds a PDF name on every row, one row for the case when there is one row.
     */
    private static Discovery rows(Format format, String delimiter, List<List<String>> rows) {
        if (rows.isEmpty()) return new Discovery(format, new Layout(delimiter, false, Rows.PER_DOCUMENT, ";"), 0,
                List.of(), null, null);
        boolean header = header(rows);
        List<String> names = header ? rows.get(0) : List.of();
        List<List<String>> data = header ? rows.subList(1, rows.size()) : rows;
        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.Set<String> twice = new java.util.HashSet<>();
        for (String n : names) if (!seen.add(n.strip().toLowerCase(Locale.ROOT))) twice.add(n.strip().toLowerCase(Locale.ROOT));
        List<FoundField> fields = new ArrayList<>();
        String filesPath = null;
        boolean oneRowList = false;
        for (int i = 0; i < Math.min(columns, MAX_FIELDS); i++) {
            String column = format == Format.XLSX ? "column " + letters(i) : "column " + (i + 1);
            String name = i < names.size() && !names.get(i).isBlank() ? names.get(i).strip() : column;
            String path = i < names.size() && !names.get(i).isBlank()
                    && !twice.contains(names.get(i).strip().toLowerCase(Locale.ROOT)) ? name : column;
            final int index = i;
            List<String> values = data.stream().map(r -> index < r.size() ? r.get(index).strip() : "").toList();
            String first = values.stream().filter(v -> !v.isBlank()).findFirst().orElse(null);
            fields.add(field(name, path, data.size() > 1, first, null));
            if (filesPath == null && !values.isEmpty() && values.stream().allMatch(TriggerFileDiscoverer::splitPdfs)) {
                filesPath = path;
                oneRowList = data.size() == 1 && values.get(0).contains(";");
            }
        }
        Rows shape = data.size() == 1 && (filesPath == null || oneRowList) ? Rows.ONE_ROW : Rows.PER_DOCUMENT;
        return new Discovery(format, new Layout(delimiter, header, shape, ";"), data.size(), fields, filesPath, null);
    }

    /** A header: the first row's cells are all names (each starts with a letter, none a PDF name) and rows follow. */
    private static boolean header(List<List<String>> rows) {
        if (rows.size() < 2) return false;
        List<String> first = rows.get(0);
        for (String cell : first) {
            String c = cell.strip();
            if (c.isEmpty() || !Character.isLetter(c.charAt(0)) || pdf(c) || c.length() > 64) return false;
        }
        return true;
    }

    private static String letters(int index) {
        StringBuilder out = new StringBuilder();
        int n = index + 1;
        while (n > 0) { int r = (n - 1) % 26; out.insert(0, (char) ('A' + r)); n = (n - 1) / 26; }
        return out.toString();
    }

    // ---- FIXED_WIDTH ----

    /**
     * Two or more lines whose columns line up: the character places blank on every line split the columns (at least
     * two). The first line is a header when it holds only letters and spaces and a later line holds a digit.
     */
    private static Discovery fixedWidth(List<String> all) {
        List<String> lines = all.stream().filter(l -> !l.isBlank()).toList();
        if (lines.size() < 2) return null;
        int width = lines.stream().mapToInt(String::length).max().orElse(0);
        boolean[] used = new boolean[width];
        for (String line : lines) {
            for (int i = 0; i < line.length(); i++) if (line.charAt(i) != ' ') used[i] = true;
        }
        List<int[]> spans = new ArrayList<>();
        int start = -1;
        for (int i = 0; i <= width; i++) {
            boolean u = i < width && used[i];
            if (u && start < 0) start = i;
            if (!u && start >= 0) { spans.add(new int[] {start + 1, i}); start = -1; }
        }
        if (spans.size() < 2 || spans.size() > MAX_FIELDS) return null;
        boolean header = lines.get(0).chars().allMatch(c -> Character.isLetter(c) || c == ' ' || c == '_')
                && lines.subList(1, lines.size()).stream().anyMatch(l -> l.chars().anyMatch(Character::isDigit));
        List<String> data = header ? lines.subList(1, lines.size()) : lines;
        List<FoundField> fields = new ArrayList<>();
        String filesPath = null;
        for (int[] span : spans) {
            String path = "characters " + span[0] + "-" + span[1];
            String name = header ? TriggerTables.characters(lines.get(0), span[0], span[1]) : path;
            if (name.isEmpty()) name = path;
            List<String> values = data.stream().map(l -> TriggerTables.characters(l, span[0], span[1])).toList();
            String first = values.stream().filter(v -> !v.isBlank()).findFirst().orElse(null);
            fields.add(field(name, path, data.size() > 1, first, null));
            if (filesPath == null && values.stream().allMatch(TriggerFileDiscoverer::pdf)) filesPath = path;
        }
        Rows shape = data.size() == 1 ? Rows.ONE_ROW : Rows.PER_DOCUMENT;
        return new Discovery(Format.FIXED_WIDTH, new Layout(null, header, shape, ";"), data.size(), fields,
                filesPath, null);
    }

    /** For tests: the rule a discovery suggests (no case fields picked). */
    static TriggerFileRule suggestedRule(Discovery d, String pattern) {
        return new TriggerFileRule(d.format(), pattern, Map.of(), d.filesPath(), d.fileNamePath(), null, null, null,
                Map.of(), null, Map.of(), null, null, d.layout(), null);
    }
}
