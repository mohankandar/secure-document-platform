package com.securedoc.platform.application.intake.watched.trigger;

import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.pipeline.PipelinePriority;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Task 0293: what one trigger file gave under its folder's {@link TriggerFileRule}.
 *
 * @param refusal     why the drop is refused, or null
 * @param refusedAt   the setting or field key the refusal came from (never a value), or null
 * @param identifiers case field key to its value (values: never logged, never in {@link #toString()})
 * @param priority    the mapped priority, or null (the folder's)
 * @param level       the mapped level, or null (the folder's)
 * @param files       the files the trigger file lists, or null when it lists none (every PDF in the drop)
 * @param notFound    our fields whose path found nothing (they keep the folder's setting)
 */
public record TriggerFileReading(IntakeRejectionCode refusal, String refusedAt, Map<String, String> identifiers,
                                 PipelinePriority priority, SensitivityLevel level, List<ListedFile> files,
                                 List<String> notFound) {

    /** One listed file: its name in the drop and the sender's ids (both optional). */
    public record ListedFile(String name, String documentId, String replaces) {
        @Override public String toString() { return "ListedFile[name]"; }
    }

    public TriggerFileReading {
        identifiers = identifiers == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(identifiers));
        files = files == null ? null : List.copyOf(files);
        notFound = notFound == null ? List.of() : List.copyOf(notFound);
    }

    public static TriggerFileReading refused(IntakeRejectionCode code, String at) {
        return new TriggerFileReading(code, at, Map.of(), null, null, null, List.of());
    }

    public boolean isRefused() { return refusal != null; }

    /** Values never appear in a text form of this. */
    @Override
    public String toString() {
        return "TriggerFileReading[refusal=" + refusal + ", at=" + refusedAt + ", fields=" + identifiers.keySet()
                + ", files=" + (files == null ? "all" : files.size()) + "]";
    }
}
