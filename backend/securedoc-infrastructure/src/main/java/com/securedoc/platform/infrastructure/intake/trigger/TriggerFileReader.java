package com.securedoc.platform.infrastructure.intake.trigger;

import com.securedoc.platform.application.casefields.CaseFieldText;
import com.securedoc.platform.application.intake.migration.WorkListReaderPort;
import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReading;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReading.ListedFile;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.pipeline.PipelinePriority;
import com.securedoc.platform.infrastructure.casefields.CaseFieldJson;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Task 0293: reads a customer's JSON (JSON Pointer) or XML (XPath 1.0, the JDK's own) trigger file through its folder's
 * rule. XML is read with no DOCTYPE at all, no external entities, DTDs or schemas, and secure processing on. Nothing
 * read is logged; a refusal names the setting or field key it came from.
 */
@Component
public class TriggerFileReader implements TriggerFileReaderPort, WorkListReaderPort {

    private final ObjectMapper json = JsonMapper.builderWithJackson2Defaults().build();

    @Override
    public TriggerFileReading read(TriggerFileRule rule, byte[] content) {
        if (content == null || content.length > MAX_BYTES) {
            return TriggerFileReading.refused(IntakeRejectionCode.MALFORMED_TRIGGER, "file");
        }
        return switch (rule.format()) {
            case JSON -> readJson(rule, content);
            case XML -> readXml(rule, content);
            // A marker's content is not read; LexaVault JSON is read by the folder adapter as before.
            case MARKER -> new TriggerFileReading(null, null, Map.of(), null, null, null, List.of());
            case DELIMITED, FIXED_WIDTH, XLSX -> readRows(rule, content);
            case KEY_VALUE -> readKeyValues(rule, content);
            case LEXAVAULT_JSON -> throw new IllegalArgumentException("LexaVault JSON is read by the folder adapter");
        };
    }

    /**
     * Task 0308: a migration work list, one row per contract. Rows formats use 0304's rows (header skipped, blank rows
     * skipped); JSON and XML take each item at {@code rowsPath} and read the two values within it. A value found more
     * than once in one item, or a list over {@link WorkListReaderPort#MAX_ROWS} rows, is refused.
     */
    @Override
    public WorkListReaderPort.Reading read(WorkListReaderPort.Format format, byte[] content) {
        if (content == null || content.length == 0 || content.length > WorkListReaderPort.MAX_LIST_BYTES) {
            return WorkListReaderPort.Reading.refused("file");
        }
        if (!format.problems().isEmpty()) return WorkListReaderPort.Reading.refused("format");
        try {
            List<WorkListReaderPort.Row> out = new ArrayList<>();
            switch (format.format()) {
                case DELIMITED, FIXED_WIDTH, XLSX -> {
                    List<Row> rows = rowsOf(format.asRule(), content, WorkListReaderPort.MAX_ROWS + 1);
                    if (rows.size() > WorkListReaderPort.MAX_ROWS) return WorkListReaderPort.Reading.refused("rows");
                    for (Row row : rows) {
                        out.add(new WorkListReaderPort.Row(out.size() + 1, blankToNull(row, format.contractPath()),
                                blankToNull(row, format.entityPath())));
                    }
                }
                case JSON -> {
                    JsonNode root;
                    try {
                        root = json.readTree(content);
                    } catch (RuntimeException unreadable) {
                        return WorkListReaderPort.Reading.refused("file");
                    }
                    if (root == null || !(root.isObject() || root.isArray())) return WorkListReaderPort.Reading.refused("file");
                    if (!items(jsonFinder(), root, format, out)) return WorkListReaderPort.Reading.refused("rows");
                }
                case XML -> {
                    Document document;
                    try {
                        document = safeBuilder().parse(new ByteArrayInputStream(content));
                    } catch (Exception unreadable) {
                        return WorkListReaderPort.Reading.refused("file");
                    }
                    if (!items(xmlFinder(), (Node) document, format, out)) return WorkListReaderPort.Reading.refused("rows");
                }
                default -> {
                    return WorkListReaderPort.Reading.refused("format");
                }
            }
            return new WorkListReaderPort.Reading(out, null);
        } catch (Refusal refusal) {
            return WorkListReaderPort.Reading.refused(refusal.at);
        } catch (TriggerTables.Unreadable unreadable) {
            return WorkListReaderPort.Reading.refused("file");
        }
    }

    /** Each item at the rows path as one row; false when there are too many. */
    private static <N> boolean items(Finder<N> finder, N root, WorkListReaderPort.Format format,
                                     List<WorkListReaderPort.Row> out) {
        List<N> items = finder.all(root, format.rowsPath());
        if (items.size() > WorkListReaderPort.MAX_ROWS) return false;
        for (N item : items) {
            out.add(new WorkListReaderPort.Row(out.size() + 1, one(finder, item, format.contractPath(), "contractNumber"),
                    one(finder, item, format.entityPath(), "entityId")));
        }
        return true;
    }

    /** Thrown inside one reading: a refusal at a setting or field key. */
    private static final class Refusal extends RuntimeException {
        final IntakeRejectionCode code;
        final String at;
        Refusal(IntakeRejectionCode code, String at) {
            super(null, null, false, false);
            this.code = code;
            this.at = at;
        }
    }

    private static Refusal malformed(String at) { return new Refusal(IntakeRejectionCode.MALFORMED_TRIGGER, at); }

    /** One way of finding values: JSON or XML. */
    private interface Finder<N> {
        /** Every value at the path; empty when none. */
        List<N> all(N from, String path);
        /** The text of one scalar value; refused when it is not one. */
        String scalar(N value, String at);
        /** A case field's value (several values joined as the field rules expect), or null. */
        String field(List<N> values, String at);
    }

    private <N> TriggerFileReading map(TriggerFileRule rule, N root, Finder<N> finder) {
        try {
            List<String> notFound = new ArrayList<>();
            if (rule.entityCheckPath() != null) {
                String found = one(finder, root, rule.entityCheckPath(), "entityCheck");
                if (found == null || !found.strip().equals(rule.entityCheckValue())) {
                    throw new Refusal(IntakeRejectionCode.WRONG_ENTITY, "entityCheck");
                }
            }
            Map<String, String> identifiers = new LinkedHashMap<>();
            rule.fields().forEach((key, path) -> {
                String value = finder.field(finder.all(root, path), key);
                if (value == null || value.isBlank()) notFound.add(key);
                else identifiers.put(key, value);
            });
            PipelinePriority priority = null;
            if (rule.priorityPath() != null) {
                String word = one(finder, root, rule.priorityPath(), "priority");
                if (word == null) notFound.add("priority");
                else priority = priority(word, rule.priorityWords());
            }
            SensitivityLevel level = null;
            if (rule.levelPath() != null) {
                String word = one(finder, root, rule.levelPath(), "level");
                if (word == null) notFound.add("level");
                else level = level(word, rule.levelWords());
            }
            List<ListedFile> files = null;
            if (rule.filesPath() != null) {
                List<N> entries = finder.all(root, rule.filesPath());
                if (!entries.isEmpty()) {
                    files = new ArrayList<>();
                    for (N entry : entries) {
                        String name = rule.fileNamePath() == null ? finder.scalar(entry, "files")
                                : one(finder, entry, rule.fileNamePath(), "files");
                        if (name == null || name.isBlank()) throw malformed("files");
                        files.add(new ListedFile(name.strip(), optional(finder, entry, rule.documentIdPath(), "files"),
                                optional(finder, entry, rule.replacesPath(), "files")));
                    }
                } else {
                    notFound.add("files");
                }
            }
            return new TriggerFileReading(null, null, identifiers, priority, level, files, notFound);
        } catch (Refusal refusal) {
            return TriggerFileReading.refused(refusal.code, refusal.at);
        }
    }

    private static <N> String one(Finder<N> finder, N from, String path, String at) {
        List<N> found = finder.all(from, path);
        if (found.isEmpty()) return null;
        if (found.size() > 1) throw malformed(at);
        String text = finder.scalar(found.get(0), at);
        return text == null || text.isBlank() ? null : text.strip();
    }

    private static <N> String optional(Finder<N> finder, N from, String path, String at) {
        return path == null ? null : one(finder, from, path, at);
    }

    /** The customer's word through the table, else one of ours; anything else is refused, never guessed. */
    static PipelinePriority priority(String word, Map<String, String> words) {
        String ours = lookUp(word, words);
        return switch (ours.toUpperCase(Locale.ROOT)) {
            case "URGENT" -> PipelinePriority.URGENT;
            case "NORMAL" -> PipelinePriority.NORMAL;
            case "LOW" -> PipelinePriority.LOW;
            default -> throw malformed("priority");
        };
    }

    static SensitivityLevel level(String word, Map<String, String> words) {
        String ours = lookUp(word, words).toUpperCase(Locale.ROOT);
        for (SensitivityLevel level : SensitivityLevel.values()) {
            if (level.name().equals(ours)) return level;
        }
        throw malformed("level");
    }

    private static String lookUp(String word, Map<String, String> words) {
        for (var entry : words.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(word)) return entry.getValue();
        }
        return word;
    }

    // ---- JSON ----

    private TriggerFileReading readJson(TriggerFileRule rule, byte[] content) {
        JsonNode root;
        try {
            root = json.readTree(content);
        } catch (RuntimeException unreadable) {
            return TriggerFileReading.refused(IntakeRejectionCode.MALFORMED_TRIGGER, "file");
        }
        if (root == null || !(root.isObject() || root.isArray())) {
            return TriggerFileReading.refused(IntakeRejectionCode.MALFORMED_TRIGGER, "file");
        }
        return map(rule, root, jsonFinder());
    }

    private Finder<JsonNode> jsonFinder() {
        return new Finder<JsonNode>() {
            @Override public List<JsonNode> all(JsonNode from, String path) {
                JsonNode found;
                try {
                    found = from.at(path);
                } catch (IllegalArgumentException badPointer) {
                    throw malformed("path");
                }
                if (found == null || found.isMissingNode() || found.isNull()) return List.of();
                if (!found.isArray()) return List.of(found);
                List<JsonNode> items = new ArrayList<>();
                found.forEach(item -> { if (!item.isNull()) items.add(item); });
                return items;
            }
            @Override public String scalar(JsonNode value, String at) {
                if (value.isContainer()) throw malformed(at);
                return value.isString() ? value.stringValue() : value.toString();
            }
            @Override public String field(List<JsonNode> values, String at) {
                if (values.isEmpty()) return null;
                if (values.size() == 1) return CaseFieldJson.text(values.get(0));
                return CaseFieldJson.text(json.valueToTree(values));
            }
        };
    }

    // ---- Task 0304: rows (DELIMITED, FIXED_WIDTH, XLSX) and KEY_VALUE ----

    /** One row: the value at a path (a column), or null when the row has no such column. */
    private interface Row {
        String at(String path);
    }

    /** The rows of values: the header row (when the layout has one) is not among them. */
    static List<Row> rowsOf(TriggerFileRule rule, byte[] content) {
        return rowsOf(rule, content, TriggerTables.MAX_ROWS);
    }

    /** The same with another row limit, the header row included (task 0308: a work list). */
    static List<Row> rowsOf(TriggerFileRule rule, byte[] content, int maxRows) {
        TriggerFileRule.Layout layout = rule.layout();
        if (rule.format() == TriggerFileRule.Format.FIXED_WIDTH) {
            List<String> lines = new ArrayList<>(TriggerTables.lines(TriggerTables.text(content), maxRows));
            if (layout.header() && !lines.isEmpty()) lines.remove(0);
            List<Row> rows = new ArrayList<>();
            for (String line : lines) {
                if (line.isBlank()) continue;
                rows.add(path -> {
                    int[] span = TriggerFileRule.characters(path);
                    return span == null ? null : TriggerTables.characters(line, span[0], span[1]);
                });
            }
            return rows;
        }
        List<List<String>> cells = rule.format() == TriggerFileRule.Format.XLSX
                ? XlsxSheet.rows(content, MAX_BYTES, maxRows)
                : TriggerTables.delimited(TriggerTables.text(content), layout.delimiter().charAt(0), maxRows);
        Map<String, Integer> names = new LinkedHashMap<>();
        int first = 0;
        if (layout.header() && !cells.isEmpty()) {
            List<String> header = cells.get(0);
            for (int i = 0; i < header.size(); i++) {
                String name = header.get(i).strip().toLowerCase(Locale.ROOT);
                // A name twice is no name: that column is reached as "column N" only.
                if (!name.isEmpty()) names.merge(name, i, (a, b) -> -1);
            }
            first = 1;
        }
        List<Row> rows = new ArrayList<>();
        for (List<String> row : cells.subList(first, cells.size())) {
            if (row.stream().allMatch(String::isBlank)) continue;
            rows.add(path -> {
                Integer index = names.get(path.strip().toLowerCase(Locale.ROOT));
                if (index == null) index = TriggerFileRule.columnIndex(path);
                if (index < 0) return null;
                return index < row.size() ? row.get(index).strip() : "";
            });
        }
        return rows;
    }

    private TriggerFileReading readRows(TriggerFileRule rule, byte[] content) {
        List<Row> rows;
        try {
            rows = rowsOf(rule, content);
        } catch (TriggerTables.Unreadable unreadable) {
            return TriggerFileReading.refused(IntakeRejectionCode.MALFORMED_TRIGGER, unreadable.getMessage());
        }
        boolean oneRow = rule.layout().rows() == TriggerFileRule.Rows.ONE_ROW;
        try {
            if (oneRow && rows.size() != 1) throw malformed("rows");
            Values values = path -> {
                List<String> out = new ArrayList<>();
                for (Row row : rows) {
                    String v = row.at(path);
                    if (v != null && !v.isBlank()) out.add(v.strip());
                }
                return out;
            };
            List<ListedFile> files = null;
            List<String> notFound = new ArrayList<>();
            if (rule.filesPath() != null) {
                if (oneRow) {
                    files = split(values.of(rule.filesPath()), rule.layout().listSeparator());
                } else {
                    files = new ArrayList<>();
                    for (Row row : rows) {
                        String name = row.at(rule.filesPath());
                        // One row per document: a row without its file name is not a document row.
                        if (name == null || name.isBlank()) throw malformed("files");
                        files.add(new ListedFile(name.strip(), blankToNull(row, rule.documentIdPath()),
                                blankToNull(row, rule.replacesPath())));
                    }
                }
                if (files.isEmpty()) { files = null; notFound.add("files"); }
            }
            return mapValues(rule, values, true, files, notFound);
        } catch (Refusal refusal) {
            return TriggerFileReading.refused(refusal.code, refusal.at);
        }
    }

    private static String blankToNull(Row row, String path) {
        if (path == null) return null;
        String v = row.at(path);
        return v == null || v.isBlank() ? null : v.strip();
    }

    private TriggerFileReading readKeyValues(TriggerFileRule rule, byte[] content) {
        Map<String, List<String>> keyValues;
        try {
            keyValues = TriggerTables.keyValues(TriggerTables.text(content));
        } catch (TriggerTables.Unreadable unreadable) {
            return TriggerFileReading.refused(IntakeRejectionCode.MALFORMED_TRIGGER, unreadable.getMessage());
        }
        Values values = path -> TriggerTables.valuesOf(keyValues, path).stream()
                .filter(v -> !v.isBlank()).map(String::strip).toList();
        try {
            List<ListedFile> files = null;
            List<String> notFound = new ArrayList<>();
            if (rule.filesPath() != null) {
                files = split(values.of(rule.filesPath()), rule.layout().listSeparator());
                if (files.isEmpty()) { files = null; notFound.add("files"); }
            }
            return mapValues(rule, values, false, files, notFound);
        } catch (Refusal refusal) {
            return TriggerFileReading.refused(refusal.code, refusal.at);
        }
    }

    /** Every non-blank value at a path, in order. */
    private interface Values {
        List<String> of(String path);
    }

    /**
     * The case's values. {@code rowsMustAgree}: one row per document, so each field has one value however many rows
     * hold it, else the file disagrees with itself (LV-INT-031 at the field). KEY_VALUE: a key given several times
     * fills its field with all of them, as an XML element given several times does.
     */
    private static TriggerFileReading mapValues(TriggerFileRule rule, Values values, boolean rowsMustAgree,
                                                List<ListedFile> files, List<String> notFound) {
        if (rule.entityCheckPath() != null) {
            String found = agreed(values.of(rule.entityCheckPath()), "entityCheck");
            if (found == null || !found.equals(rule.entityCheckValue())) {
                throw new Refusal(IntakeRejectionCode.WRONG_ENTITY, "entityCheck");
            }
        }
        Map<String, String> identifiers = new LinkedHashMap<>();
        rule.fields().forEach((key, path) -> {
            List<String> found = values.of(path);
            String value;
            if (rowsMustAgree) {
                value = agreed(found, key);
            } else {
                List<String> distinct = found.stream().distinct().toList();
                value = distinct.isEmpty() ? null : distinct.size() == 1 ? distinct.get(0) : CaseFieldText.several(distinct);
            }
            if (value == null) notFound.add(key);
            else identifiers.put(key, value);
        });
        PipelinePriority priority = null;
        if (rule.priorityPath() != null) {
            String word = agreed(values.of(rule.priorityPath()), "priority");
            if (word == null) notFound.add("priority");
            else priority = priority(word, rule.priorityWords());
        }
        SensitivityLevel level = null;
        if (rule.levelPath() != null) {
            String word = agreed(values.of(rule.levelPath()), "level");
            if (word == null) notFound.add("level");
            else level = level(word, rule.levelWords());
        }
        return new TriggerFileReading(null, null, identifiers, priority, level, files, notFound);
    }

    /** The one value the rows agree on (empty rows agree with any), or null; two different values are refused. */
    private static String agreed(List<String> found, String at) {
        String value = null;
        for (String v : found) {
            if (value == null) value = v;
            else if (!value.equals(v)) throw malformed(at);
        }
        return value;
    }

    /** A file list held in one or more values, split by the separator; names trimmed, empty parts skipped. */
    private static List<ListedFile> split(List<String> held, String separator) {
        List<ListedFile> out = new ArrayList<>();
        for (String value : held) {
            for (String part : value.split(java.util.regex.Pattern.quote(separator))) {
                if (!part.isBlank()) out.add(new ListedFile(part.strip(), null, null));
            }
        }
        return out;
    }

    // ---- XML ----

    private TriggerFileReading readXml(TriggerFileRule rule, byte[] content) {
        Document document;
        try {
            document = safeBuilder().parse(new ByteArrayInputStream(content));
        } catch (Exception unreadable) {
            // A DOCTYPE lands here too: it is refused, never read.
            return TriggerFileReading.refused(IntakeRejectionCode.MALFORMED_TRIGGER, "file");
        }
        return map(rule, (Node) document, xmlFinder());
    }

    private static Finder<Node> xmlFinder() {
        XPath xpath = safeXPath();
        return new Finder<Node>() {
            @Override public List<Node> all(Node from, String path) {
                NodeList found;
                try {
                    found = (NodeList) xpath.evaluate(path, from, XPathConstants.NODESET);
                } catch (XPathExpressionException notANodeSet) {
                    throw malformed("path");
                }
                List<Node> nodes = new ArrayList<>();
                for (int i = 0; i < found.getLength(); i++) nodes.add(found.item(i));
                return nodes;
            }
            @Override public String scalar(Node value, String at) {
                if (value.getNodeType() == Node.ELEMENT_NODE && hasChildElements(value)) throw malformed(at);
                return value.getTextContent();
            }
            @Override public String field(List<Node> values, String at) {
                List<String> texts = new ArrayList<>();
                for (Node value : values) {
                    String text = scalar(value, at);
                    if (text != null && !text.isBlank()) texts.add(text.strip());
                }
                if (texts.isEmpty()) return null;
                return texts.size() == 1 ? texts.get(0) : CaseFieldText.several(texts);
            }
        };
    }

    private static boolean hasChildElements(Node node) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i).getNodeType() == Node.ELEMENT_NODE) return true;
        }
        return false;
    }

    static DocumentBuilder safeBuilder() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setNamespaceAware(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        // Silent: the default handler prints the parser's message, which may quote the file.
        builder.setErrorHandler(new org.xml.sax.ErrorHandler() {
            @Override public void warning(org.xml.sax.SAXParseException e) { }
            @Override public void error(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException { throw e; }
            @Override public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException { throw e; }
        });
        // Nothing outside the file is ever opened.
        builder.setEntityResolver((publicId, systemId) -> { throw new java.io.IOException("No external content"); });
        return builder;
    }

    private static XPath safeXPath() {
        try {
            XPathFactory factory = XPathFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            XPath xpath = factory.newXPath();
            xpath.setXPathFunctionResolver((name, arity) -> null);
            xpath.setXPathVariableResolver(name -> null);
            return xpath;
        } catch (Exception unavailable) {
            throw new IllegalStateException("XPath is not available", unavailable);
        }
    }
}
