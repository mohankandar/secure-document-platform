package com.securedoc.platform.application.intake.watched;

import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import java.util.*;

public record WatchedFolderCandidate(
        String sourceReference,
        boolean triggerPresent,
        boolean manifestValid,
        IntakeRejectionCode rejectionCode,
        Map<String,String> businessIdentifiers,
        Map<String,String> metadata,
        List<WatchedFolderDocument> documents,
        /* Task 0073: the trigger file's, or null. */
        com.securedoc.platform.domain.pipeline.PipelinePriority priority,
        /* Task 0293: the level the folder's mapped trigger file gave, or null (the folder's level). */
        com.securedoc.platform.domain.document.SensitivityLevel level,
        /* Task 0293: the trigger mapping version the drop was read with, or null (the installed default). */
        Integer triggerMappingVersion
) {
    /** Task 0061: case field values are in no text form of this. */
    @Override
    public String toString() {
        return "WatchedFolderCandidate[" + "fields=" + businessIdentifiers.size() + "]";
    }

    public WatchedFolderCandidate(String sourceReference, boolean triggerPresent, boolean manifestValid,
                                  IntakeRejectionCode rejectionCode, Map<String,String> businessIdentifiers,
                                  Map<String,String> metadata, List<WatchedFolderDocument> documents) {
        this(sourceReference, triggerPresent, manifestValid, rejectionCode, businessIdentifiers, metadata, documents, null);
    }

    public WatchedFolderCandidate(String sourceReference, boolean triggerPresent, boolean manifestValid,
                                  IntakeRejectionCode rejectionCode, Map<String,String> businessIdentifiers,
                                  Map<String,String> metadata, List<WatchedFolderDocument> documents,
                                  com.securedoc.platform.domain.pipeline.PipelinePriority priority) {
        this(sourceReference, triggerPresent, manifestValid, rejectionCode, businessIdentifiers, metadata, documents,
                priority, null, null);
    }

    /** The same drop with these files (the intake gate's marked copies of its own). */
    public WatchedFolderCandidate withDocuments(List<WatchedFolderDocument> files) {
        return new WatchedFolderCandidate(sourceReference, triggerPresent, manifestValid, rejectionCode,
                businessIdentifiers, metadata, files, priority, level, triggerMappingVersion);
    }

    /** Task 0293: the same, read with the given mapping version. */
    public WatchedFolderCandidate withTriggerMappingVersion(Integer version) {
        return new WatchedFolderCandidate(sourceReference, triggerPresent, manifestValid, rejectionCode,
                businessIdentifiers, metadata, documents, priority, level, version);
    }

    public WatchedFolderCandidate {
        Objects.requireNonNull(sourceReference);
        businessIdentifiers = businessIdentifiers == null ? Map.of() : Map.copyOf(businessIdentifiers);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        documents = documents == null ? List.of() : List.copyOf(documents);
    }
}
