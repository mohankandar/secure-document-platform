package com.securedoc.platform.api.platform;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.watched.trigger.StoredTriggerMapping;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerMappingService;
import com.securedoc.platform.domain.error.LvErrorCode;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Task 0293: a watched folder's trigger file mapping as the Admin screen sends and reads it. Paths and words only.
 * {@code version}, {@code restoredFrom} and {@code createdAt} are read-only (ignored when sent).
 */
public record TriggerMappingBody(Integer version, String format, String pattern, Map<String, String> fields,
                                 String filesPath, String fileNamePath, String documentIdPath, String replacesPath,
                                 String priorityPath, Map<String, String> priorityWords, String levelPath,
                                 Map<String, String> levelWords, String entityCheckPath, String entityCheckValue,
                                 Integer restoredFrom, String createdAt, LayoutBody layout,
                                 ReadinessBody readiness) {

    /** Task 0304: how a DELIMITED, FIXED_WIDTH, XLSX or KEY_VALUE file is cut (null = the default). */
    public record LayoutBody(String delimiter, Boolean header, String rows, String listSeparator) { }

    /** Task 0304: when a drop is ready (null = when the trigger file is there). */
    public record ReadinessBody(String mode, String pattern, Integer settleSeconds) { }

    /** The rule sent; an unknown format, row shape or readiness is refused. */
    TriggerFileRule rule() {
        TriggerFileRule.Format parsed = named(TriggerFileRule.Format.class, format, "format must be one of "
                + java.util.Arrays.toString(TriggerFileRule.Format.values()));
        TriggerFileRule.Layout l = layout == null ? null : new TriggerFileRule.Layout(layout.delimiter(),
                Boolean.TRUE.equals(layout.header()),
                layout.rows() == null ? null : named(TriggerFileRule.Rows.class, layout.rows(),
                        "layout.rows must be PER_DOCUMENT or ONE_ROW"), layout.listSeparator());
        TriggerFileRule.Readiness r = readiness == null ? null : new TriggerFileRule.Readiness(
                readiness.mode() == null ? null : named(TriggerFileRule.ReadinessMode.class, readiness.mode(),
                        "readiness.mode must be TRIGGER, MANIFEST_AND_MARKER or LOCK_WHILE_WRITING"),
                readiness.pattern(), readiness.settleSeconds() == null ? 0 : readiness.settleSeconds());
        return new TriggerFileRule(parsed, pattern, fields, filesPath, fileNamePath, documentIdPath, replacesPath,
                priorityPath, priorityWords, levelPath, levelWords, entityCheckPath, entityCheckValue, l, r);
    }

    private static <E extends Enum<E>> E named(Class<E> type, String name, String refusal) {
        try {
            return Enum.valueOf(type, name == null ? "" : name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new ValidationException(LvErrorCode.CFG_001, refusal);
        }
    }

    static TriggerMappingBody of(Integer version, TriggerFileRule r, Integer restoredFrom, String createdAt) {
        TriggerFileRule.Layout l = r.layout();
        TriggerFileRule.Readiness ready = r.readiness();
        return new TriggerMappingBody(version, r.format().name(), r.pattern(), r.fields(), r.filesPath(), r.fileNamePath(),
                r.documentIdPath(), r.replacesPath(), r.priorityPath(), r.priorityWords(), r.levelPath(), r.levelWords(),
                r.entityCheckPath(), r.entityCheckValue(), restoredFrom, createdAt,
                new LayoutBody(l.delimiter(), l.header(), l.rows().name(), l.listSeparator()),
                new ReadinessBody(ready.mode().name(), ready.pattern(), ready.settleSeconds()));
    }

    static TriggerMappingBody of(TriggerMappingService.Current current) {
        return of(current.version(), current.rule(), null, null);
    }

    static TriggerMappingBody of(StoredTriggerMapping stored) {
        return of(stored.version(), stored.rule(), stored.restoredFrom(), stored.createdAt().toString());
    }

    /**
     * Test: a sample trigger file, read with the mapping sent (or the folder's own when none is sent). Task 0304: the
     * sample as text ({@code sample}) or as the file's bytes in base64 ({@code sampleBase64}, so an .xlsx is sent as it
     * is); one of the two. Task 0304 (design 2a): {@code dropNames}, optional, the names in a drop; Test then also says
     * whether that drop would be taken now or would wait, and why.
     */
    public record TestRequest(TriggerMappingBody mapping, String sample, String sampleBase64, List<String> dropNames) {
        public TestRequest(TriggerMappingBody mapping, String sample, String sampleBase64) {
            this(mapping, sample, sampleBase64, null);
        }

        byte[] bytes() { return sampleBytes(sample, sampleBase64); }
        @Override public String toString() { return "TestRequest[sample]"; }
    }

    /** Task 0304: an example trigger file, its bytes in base64. Held for this request only. */
    public record DiscoverRequest(String sampleBase64) {
        byte[] bytes() { return sampleBytes(null, sampleBase64); }
        @Override public String toString() { return "DiscoverRequest[sample]"; }
    }

    static byte[] sampleBytes(String text, String base64) {
        if (base64 != null && !base64.isBlank()) {
            if (text != null && !text.isEmpty()) {
                throw new ValidationException(LvErrorCode.CFG_001, "Send the sample once: as text or as a file");
            }
            // Over the size limit by more than base64's own growth: refused before it is decoded.
            if (base64.length() > (TriggerFileReaderPort.MAX_BYTES / 3 + 2) * 4 + 4) {
                throw new ValidationException(LvErrorCode.CFG_001, "The sample is over the size limit");
            }
            try {
                return java.util.Base64.getMimeDecoder().decode(base64);
            } catch (IllegalArgumentException notBase64) {
                throw new ValidationException(LvErrorCode.CFG_001, "The sample is not readable");
            }
        }
        if (text == null) throw new ValidationException(LvErrorCode.CFG_001, "A sample is needed");
        return text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}
