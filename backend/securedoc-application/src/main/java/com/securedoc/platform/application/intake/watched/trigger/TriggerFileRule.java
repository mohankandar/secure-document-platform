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
 */
public record TriggerFileRule(Format format, String pattern, Map<String, String> fields, String filesPath,
                              String fileNamePath, String documentIdPath, String replacesPath, String priorityPath,
                              Map<String, String> priorityWords, String levelPath, Map<String, String> levelWords,
                              String entityCheckPath, String entityCheckValue) {

    public enum Format { LEXAVAULT_JSON, JSON, XML, MARKER }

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
    }

    /** Today's rule: the installed trigger file name, read as LexaVault JSON. */
    public static TriggerFileRule lexaVaultJson(String triggerFileName) {
        return new TriggerFileRule(Format.LEXAVAULT_JSON, triggerFileName, Map.of(), null, null, null, null, null,
                Map.of(), null, Map.of(), null, null);
    }

    /** The reasons this rule can't be used; empty when it can. Names field keys and settings only. */
    public java.util.List<String> problems() {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (pattern.isEmpty() || pattern.length() > 120 || !PATTERN.matcher(pattern).matches()
                || pattern.chars().filter(c -> c == '*').count() > 1 || pattern.equals("*")
                || pattern.equals(".") || pattern.equals("..") || pattern.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            out.add("pattern: a file name, or one * with a name or an extension (never *.pdf, never a folder)");
        }
        boolean paths = format == Format.JSON || format == Format.XML;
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
        }
        // A case is URGENT, NORMAL or LOW; BULK belongs to a Bulk source, never to a file.
        words("priorityWords", priorityWords, out, w -> java.util.Set.of(PipelinePriority.URGENT.name(),
                PipelinePriority.NORMAL.name(), PipelinePriority.LOW.name()).contains(w));
        words("levelWords", levelWords, out, w -> {
            try { SensitivityLevel.valueOf(w); return true; } catch (IllegalArgumentException e) { return false; }
        });
        if (!paths && (!priorityWords.isEmpty() || !levelWords.isEmpty())) out.add("format: " + format + " reads no words");
        return out;
    }

    private void checkPath(String name, String path, java.util.List<String> out) {
        if (path == null || path.isBlank()) { out.add(name + ": a path is needed"); return; }
        if (path.length() > MAX_TEXT) { out.add(name + ": at most " + MAX_TEXT + " characters"); return; }
        if (format == Format.JSON && !(path.startsWith("/") || path.isEmpty())) {
            out.add(name + ": a JSON Pointer starts with /");
        }
        if (format == Format.XML && (path.contains("document(") || path.contains("doc(") || path.contains("$"))) {
            out.add(name + ": a plain XPath (no functions that open files, no variables)");
        }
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

    /** True when a file name matches this rule's pattern (case ignored, as on Windows). */
    public boolean matches(String fileName) {
        if (fileName == null) return false;
        String name = fileName.toLowerCase(Locale.ROOT);
        String p = pattern.toLowerCase(Locale.ROOT);
        int star = p.indexOf('*');
        if (star < 0) return name.equals(p);
        String head = p.substring(0, star), tail = p.substring(star + 1);
        return name.length() >= head.length() + tail.length() && name.startsWith(head) && name.endsWith(tail);
    }
}
