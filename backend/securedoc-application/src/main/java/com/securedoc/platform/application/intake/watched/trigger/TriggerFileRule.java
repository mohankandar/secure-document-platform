package com.securedoc.platform.application.intake.watched.trigger;

import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.pipeline.PipelinePriority;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Task 0293 (owner 8 Dec, R5): how one watched folder's trigger file is found and read, set by the entity's IT
 * Administrator, never coded. {@link Format#LEXAVAULT_JSON} is today's form ({@code businessIdentifiers},
 * {@code metadata}, {@code priority}, {@code files}) and the default; JSON and XML are the customer's own files, read
 * through the paths below (JSON Pointer, XPath 1.0); {@link Format#MARKER} is a file whose content is not read.
 *
 * <p>Paths are not values: a rule holds no document value, so it may be shown, stored and audited.</p>
 *
 * @param pattern         the trigger file's name, or {@code *.ext} / {@code name*.ext}: one {@code *} at most, no folder
 * @param fields          our case field key to the path of its value in the customer's file
 * @param filesPath       the path of the list of files (each item: the file name, or an entry holding it); null = every
 *                        PDF in the drop
 * @param fileNamePath    within one item of {@code filesPath}, the path of the file name; null = the item itself
 * @param documentIdPath  within one item, the sender's id for the file (optional)
 * @param replacesPath    within one item, the id of the document it replaces (optional)
 * @param priorityPath    the path of the case priority (optional); its words through {@code priorityWords}
 * @param priorityWords   the customer's word to ours (URGENT, NORMAL, LOW); our own words need no entry
 * @param levelPath       the path of the case level (optional); its words through {@code levelWords}
 * @param levelWords      the customer's word to ours (STANDARD, CONFIDENTIAL, HIGHLY_CONFIDENTIAL)
 * @param entityCheckPath the path of a value that must equal {@code entityCheckValue} (optional): a file meant for
 *                        another entity is refused, never routed elsewhere
 * @param layout          task 0304: how a DELIMITED, FIXED_WIDTH, XLSX or KEY_VALUE file is cut into values
 * @param readiness       task 0304: when a drop is ready (the trigger file, a manifest and its marker, or no lock)
 *
 * <p>Task 0304 paths for the formats without a path language: DELIMITED and XLSX, the header's name or
 * {@code column N} (XLSX also {@code column C}); KEY_VALUE, the key; FIXED_WIDTH, {@code characters F-T} (1-based,
 * both included). In DELIMITED, FIXED_WIDTH and XLSX, {@code filesPath}, {@code documentIdPath} and
 * {@code replacesPath} are columns of the same row; {@code fileNamePath} is not used.</p>
 */
public record TriggerFileRule(Format format, String pattern, Map<String, String> fields, String filesPath,
                              String fileNamePath, String documentIdPath, String replacesPath, String priorityPath,
                              Map<String, String> priorityWords, String levelPath, Map<String, String> levelWords,
                              String entityCheckPath, String entityCheckValue, Layout layout, Readiness readiness) {

    public enum Format {
        LEXAVAULT_JSON, JSON, XML, MARKER, DELIMITED, KEY_VALUE, FIXED_WIDTH, XLSX;

        /** Formats whose values are found through a path. */
        public boolean readsPaths() { return this != LEXAVAULT_JSON && this != MARKER; }

        /** Formats read as rows (task 0304). */
        public boolean rows() { return this == DELIMITED || this == FIXED_WIDTH || this == XLSX; }
    }

    /** Task 0304: one row per document (the rows agree on the case's fields), or one row for the case. */
    public enum Rows { PER_DOCUMENT, ONE_ROW }

    /**
     * Task 0304: how a file without a path language is cut into values.
     *
     * @param delimiter     DELIMITED: one character ({@code \t} for a tab); null elsewhere
     * @param header        DELIMITED, FIXED_WIDTH, XLSX: the first line or row holds the column names
     * @param rows          DELIMITED, FIXED_WIDTH, XLSX: the rows' shape
     * @param listSeparator the separator of a file list held in one value (ONE_ROW, KEY_VALUE)
     */
    public record Layout(String delimiter, boolean header, Rows rows, String listSeparator) {
        public static final Layout NONE = new Layout(null, false, Rows.PER_DOCUMENT, ";");

        public Layout {
            if ("\\t".equals(delimiter) || "tab".equalsIgnoreCase(delimiter == null ? "" : delimiter)) delimiter = "\t";
            delimiter = delimiter == null || delimiter.isEmpty() ? null : delimiter;
            rows = rows == null ? Rows.PER_DOCUMENT : rows;
            listSeparator = listSeparator == null || listSeparator.isEmpty() ? ";" : listSeparator;
        }
    }

    /** Task 0304: when a drop is ready, set per folder. */
    public enum ReadinessMode { TRIGGER, MANIFEST_AND_MARKER, LOCK_WHILE_WRITING }

    /**
     * Task 0304.
     *
     * @param mode          TRIGGER (0293: the trigger file is there), MANIFEST_AND_MARKER (the trigger file, here the
     *                      manifest, and a completion marker are both there), LOCK_WHILE_WRITING (no lock file is left)
     * @param pattern       the marker's or the lock's name pattern (any extension, never *.pdf); null for TRIGGER
     * @param settleSeconds 0 = off; else nothing in the drop may have changed for this long (10 s to 1 h)
     */
    public record Readiness(ReadinessMode mode, String pattern, int settleSeconds) {
        public static final Readiness TRIGGER = new Readiness(ReadinessMode.TRIGGER, null, 0);
        public static final int DEFAULT_SETTLE = 60;
        public static final int MIN_SETTLE = 10;
        public static final int MAX_SETTLE = 3600;

        public Readiness {
            mode = mode == null ? ReadinessMode.TRIGGER : mode;
            pattern = pattern == null || pattern.isBlank() ? null : pattern.strip();
        }
    }

    /** A path or word longer than this is refused (a path is a setting, not a document). */
    public static final int MAX_TEXT = 500;
    /** At most this many mapped fields or words. */
    public static final int MAX_ENTRIES = 50;

    private static final Pattern PATTERN = Pattern.compile("[A-Za-z0-9_.\\- ]*\\*?[A-Za-z0-9_.\\- ]*");

    public TriggerFileRule {
        Objects.requireNonNull(format, "format");
        pattern = pattern == null ? "" : pattern.strip();
        fields = copy(fields);
        priorityWords = copy(priorityWords);
        levelWords = copy(levelWords);
        filesPath = blankToNull(filesPath);
        fileNamePath = blankToNull(fileNamePath);
        documentIdPath = blankToNull(documentIdPath);
        replacesPath = blankToNull(replacesPath);
        priorityPath = blankToNull(priorityPath);
        levelPath = blankToNull(levelPath);
        entityCheckPath = blankToNull(entityCheckPath);
        entityCheckValue = entityCheckValue == null ? null : entityCheckValue.strip();
        layout = layout == null ? Layout.NONE : layout;
        readiness = readiness == null ? Readiness.TRIGGER : readiness;
    }

    /** 0293's rule: no layout, ready when the trigger file is there. */
    public TriggerFileRule(Format format, String pattern, Map<String, String> fields, String filesPath,
                           String fileNamePath, String documentIdPath, String replacesPath, String priorityPath,
                           Map<String, String> priorityWords, String levelPath, Map<String, String> levelWords,
                           String entityCheckPath, String entityCheckValue) {
        this(format, pattern, fields, filesPath, fileNamePath, documentIdPath, replacesPath, priorityPath,
                priorityWords, levelPath, levelWords, entityCheckPath, entityCheckValue, null, null);
    }

    /** Today's rule: the installed trigger file name, read as LexaVault JSON. */
    public static TriggerFileRule lexaVaultJson(String triggerFileName) {
        return new TriggerFileRule(Format.LEXAVAULT_JSON, triggerFileName, Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null);
    }

    /** The reasons this rule can't be used; empty when it can. Names field keys and settings only. */
    public java.util.List<String> problems() {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!namePattern(pattern)) {
            out.add("pattern: a file name, or one * with a name or an extension (never *.pdf, never a folder)");
        }
        boolean paths = format.readsPaths();
        if (!paths) {
            if (!fields.isEmpty() || filesPath != null || priorityPath != null || levelPath != null
                    || entityCheckPath != null) {
                out.add("format: " + format + " reads no paths");
            }
        } else {
            if (fields.size() > MAX_ENTRIES) out.add("fields: at most " + MAX_ENTRIES);
            fields.forEach((key, path) -> {
                if (!key.matches("[a-z][a-z0-9_]{0,63}")) out.add("fields: a case field key is lower case: " + safe(key));
                checkPath("fields." + safe(key), path, out);
            });
            for (var e : Map.of("filesPath", opt(filesPath), "fileNamePath", opt(fileNamePath),
                    "documentIdPath", opt(documentIdPath), "replacesPath", opt(replacesPath),
                    "priorityPath", opt(priorityPath), "levelPath", opt(levelPath),
                    "entityCheckPath", opt(entityCheckPath)).entrySet()) {
                if (!e.getValue().isEmpty()) checkPath(e.getKey(), e.getValue(), out);
            }
            if (filesPath == null && (fileNamePath != null || documentIdPath != null || replacesPath != null)) {
                out.add("filesPath: needed for the paths within one file entry");
            }
            if ((entityCheckPath == null) != (entityCheckValue == null || entityCheckValue.isEmpty())) {
                out.add("entityCheck: a path and its value go together");
            }
            // JSON and XML: a list entry may hold the name; the other formats read it from filesPath itself.
            if ((format.rows() || format == Format.KEY_VALUE) && fileNamePath != null) {
                out.add("fileNamePath: " + format + " reads the file name from filesPath itself");
            }
            if (format == Format.KEY_VALUE && (documentIdPath != null || replacesPath != null)) {
                out.add("documentIdPath: KEY_VALUE lists file names only");
            }
        }
        layoutProblems(out);
        readinessProblems(out);
        // A case is URGENT, NORMAL or LOW; BULK belongs to a Bulk source, never to a file.
        words("priorityWords", priorityWords, out, w -> java.util.Set.of(PipelinePriority.URGENT.name(),
                PipelinePriority.NORMAL.name(), PipelinePriority.LOW.name()).contains(w));
        words("levelWords", levelWords, out, w -> {
            try { SensitivityLevel.valueOf(w); return true; } catch (IllegalArgumentException e) { return false; }
        });
        if (!paths && (!priorityWords.isEmpty() || !levelWords.isEmpty())) out.add("format: " + format + " reads no words");
        return out;
    }

    private void layoutProblems(java.util.List<String> out) {
        if (format == Format.DELIMITED) {
            String d = layout.delimiter();
            if (d == null || d.length() != 1 || d.charAt(0) == '"' || d.charAt(0) == '\n' || d.charAt(0) == '\r'
                    || (d.charAt(0) != '\t' && Character.isLetterOrDigit(d.charAt(0)))) {
                out.add("layout.delimiter: one character that is not a letter, a digit, a quote or a line end");
            }
        } else if (layout.delimiter() != null) {
            out.add("layout.delimiter: only DELIMITED has one");
        }
        String sep = layout.listSeparator();
        if (sep.length() > 3 || sep.isBlank() && !"\t".equals(sep)) {
            out.add("layout.listSeparator: one to three characters");
        }
        if (!format.rows() && (layout.header() || layout.rows() != Rows.PER_DOCUMENT)) {
            out.add("layout: only DELIMITED, FIXED_WIDTH and XLSX have a header and rows");
        }
    }

    private void readinessProblems(java.util.List<String> out) {
        Readiness r = readiness;
        if (r.mode() == ReadinessMode.TRIGGER) {
            if (r.pattern() != null) out.add("readiness.pattern: only a marker or a lock has one");
        } else {
            if (r.pattern() == null || !namePattern(r.pattern())) {
                out.add("readiness.pattern: a file name, or one * with a name or an extension (never *.pdf)");
            } else if (r.pattern().equalsIgnoreCase(pattern)) {
                out.add("readiness.pattern: not the same as the trigger file's");
            }
        }
        if (r.settleSeconds() != 0 && (r.settleSeconds() < Readiness.MIN_SETTLE || r.settleSeconds() > Readiness.MAX_SETTLE)) {
            out.add("readiness.settleSeconds: 0 (off), or " + Readiness.MIN_SETTLE + " to " + Readiness.MAX_SETTLE);
        }
        if (r.mode() == ReadinessMode.LOCK_WHILE_WRITING && r.settleSeconds() == 0) {
            out.add("readiness.settleSeconds: a lock needs a settle time");
        }
    }

    private static boolean namePattern(String p) {
        return !(p.isEmpty() || p.length() > 120 || !PATTERN.matcher(p).matches()
                || p.chars().filter(c -> c == '*').count() > 1 || p.equals("*")
                || p.equals(".") || p.equals("..") || p.toLowerCase(Locale.ROOT).endsWith(".pdf"));
    }

    private void checkPath(String name, String path, java.util.List<String> out) {
        if (path == null || path.isBlank()) { out.add(name + ": a path is needed"); return; }
        if (path.length() > MAX_TEXT) { out.add(name + ": at most " + MAX_TEXT + " characters"); return; }
        if (format.rows() && !column(path)) {
            out.add(name + (format == Format.FIXED_WIDTH ? ": characters F-T" : ": a header's name or column N"));
        }
        if (format == Format.JSON && !(path.startsWith("/") || path.isEmpty())) {
            out.add(name + ": a JSON Pointer starts with /");
        }
        if (format == Format.XML && (path.contains("document(") || path.contains("doc(") || path.contains("$"))) {
            out.add(name + ": a plain XPath (no functions that open files, no variables)");
        }
    }

    private static final Pattern CHARACTERS = Pattern.compile("(?i)characters\\s+(\\d{1,4})\\s*-\\s*(\\d{1,4})");
    private static final Pattern COLUMN = Pattern.compile("(?i)column\\s+(\\d{1,3}|[A-Z]{1,3})");

    private boolean column(String path) {
        if (format == Format.FIXED_WIDTH) {
            int[] span = characters(path);
            return span != null;
        }
        if (layout.header()) return true;
        return COLUMN.matcher(path).matches() && (format == Format.XLSX || path.strip().substring(6).strip().chars().allMatch(Character::isDigit));
    }

    /** {@code characters F-T} as {from, to} (1-based, both included), or null. */
    public static int[] characters(String path) {
        var m = CHARACTERS.matcher(path == null ? "" : path.strip());
        if (!m.matches()) return null;
        int from = Integer.parseInt(m.group(1)), to = Integer.parseInt(m.group(2));
        return from >= 1 && to >= from && to <= 4000 ? new int[] {from, to} : null;
    }

    /** {@code column N} (1-based) or {@code column C} (A = 1) as a 0-based index, or -1. */
    public static int columnIndex(String path) {
        var m = COLUMN.matcher(path == null ? "" : path.strip());
        if (!m.matches()) return -1;
        String c = m.group(1).toUpperCase(Locale.ROOT);
        if (Character.isDigit(c.charAt(0))) {
            int n = Integer.parseInt(c);
            return n >= 1 ? n - 1 : -1;
        }
        int n = 0;
        for (char ch : c.toCharArray()) n = n * 26 + (ch - 'A' + 1);
        return n - 1;
    }

    private static void words(String name, Map<String, String> words, java.util.List<String> out,
                              java.util.function.Predicate<String> ours) {
        if (words.size() > MAX_ENTRIES) out.add(name + ": at most " + MAX_ENTRIES);
        words.forEach((theirs, our) -> {
            if (theirs.isBlank() || theirs.length() > MAX_TEXT) out.add(name + ": a word of 1 to " + MAX_TEXT + " characters");
            if (!ours.test(our)) out.add(name + ": not one of ours: " + safe(our));
        });
    }

    private static String safe(String s) {
        return s == null ? "" : s.length() > 64 ? s.substring(0, 64) + "…" : s;
    }

    private static String opt(String s) { return s == null ? "" : s; }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.strip(); }

    private static Map<String, String> copy(Map<String, String> in) {
        if (in == null || in.isEmpty()) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        in.forEach((k, v) -> { if (k != null && v != null) out.put(k.strip(), v.strip()); });
        return java.util.Collections.unmodifiableMap(out);
    }

    /**
     * Task 0304 (design 2a, last line): what Test says for a drop holding these names. {@code waiting} is null when
     * the drop would be taken now, else why it waits: {@code trigger} (no file matches the trigger pattern),
     * {@code marker} (no completion marker), {@code lock} (a lock is left), or {@code two-triggers} (refused, not
     * waiting: two files match the pattern). From names only, as the folder reader decides it; {@code settleSeconds}
     * above 0 means a ready drop is still taken only after nothing in it has changed for that long.
     */
    public record DropCheck(String waiting, int settleSeconds) {
        public boolean takenNow() { return waiting == null; }
    }

    public DropCheck checkDrop(java.util.Collection<String> names) {
        java.util.List<String> all = names == null ? java.util.List.of()
                : names.stream().filter(Objects::nonNull).map(String::strip).filter(n -> !n.isEmpty()).toList();
        long triggers = all.stream().filter(n -> !readinessMatches(n)).filter(this::matches).count();
        boolean triggerNeeded = !(format == Format.MARKER && readiness.mode() == ReadinessMode.LOCK_WHILE_WRITING);
        String waiting = null;
        if (triggers > 1) waiting = "two-triggers";
        else if (triggerNeeded && triggers == 0) waiting = "trigger";
        else if (readiness.mode() == ReadinessMode.MANIFEST_AND_MARKER && all.stream().noneMatch(this::readinessMatches)) {
            waiting = "marker";
        } else if (readiness.mode() == ReadinessMode.LOCK_WHILE_WRITING && all.stream().anyMatch(this::readinessMatches)) {
            waiting = "lock";
        }
        return new DropCheck(waiting, readiness.settleSeconds());
    }

    /** True when a file name matches this rule's pattern (case ignored, as on Windows). */
    public boolean matches(String fileName) {
        return nameMatches(pattern, fileName);
    }

    /** Task 0304: the same match for the readiness pattern (a completion marker or a lock). */
    public boolean readinessMatches(String fileName) {
        return readiness.pattern() != null && nameMatches(readiness.pattern(), fileName);
    }

    private static boolean nameMatches(String pattern, String fileName) {
        if (fileName == null) return false;
        String name = fileName.toLowerCase(Locale.ROOT);
        String p = pattern.toLowerCase(Locale.ROOT);
        int star = p.indexOf('*');
        if (star < 0) return name.equals(p);
        String head = p.substring(0, star), tail = p.substring(star + 1);
        return name.length() >= head.length() + tail.length() && name.startsWith(head) && name.endsWith(tail);
    }
}
