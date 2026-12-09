package com.securedoc.platform.api.platform;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.watched.trigger.StoredTriggerMapping;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.intake.watched.trigger.TriggerMappingService;
import com.securedoc.platform.domain.error.LvErrorCode;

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
                                 Integer restoredFrom, String createdAt) {

    /** The rule sent; an unknown format is refused. */
    TriggerFileRule rule() {
        TriggerFileRule.Format parsed;
        try {
            parsed = TriggerFileRule.Format.valueOf(format == null ? "" : format.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new ValidationException(LvErrorCode.CFG_001, "format must be LEXAVAULT_JSON, JSON, XML or MARKER");
        }
        return new TriggerFileRule(parsed, pattern, fields, filesPath, fileNamePath, documentIdPath, replacesPath,
                priorityPath, priorityWords, levelPath, levelWords, entityCheckPath, entityCheckValue);
    }

    static TriggerMappingBody of(Integer version, TriggerFileRule r, Integer restoredFrom, String createdAt) {
        return new TriggerMappingBody(version, r.format().name(), r.pattern(), r.fields(), r.filesPath(), r.fileNamePath(),
                r.documentIdPath(), r.replacesPath(), r.priorityPath(), r.priorityWords(), r.levelPath(), r.levelWords(),
                r.entityCheckPath(), r.entityCheckValue(), restoredFrom, createdAt);
    }

    static TriggerMappingBody of(TriggerMappingService.Current current) {
        return of(current.version(), current.rule(), null, null);
    }

    static TriggerMappingBody of(StoredTriggerMapping stored) {
        return of(stored.version(), stored.rule(), stored.restoredFrom(), stored.createdAt().toString());
    }

    /** Test: a sample trigger file, read with the mapping sent (or the folder's own when none is sent). */
    public record TestRequest(TriggerMappingBody mapping, String sample) { }
}
