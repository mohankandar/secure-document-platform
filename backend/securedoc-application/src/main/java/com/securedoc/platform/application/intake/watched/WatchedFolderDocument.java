package com.securedoc.platform.application.intake.watched;

import com.securedoc.platform.application.intake.command.UploadContent;
import java.util.Objects;

/**
 * One file of a folder drop. Task 0104: the manifest may name the sender's own id for it ({@code documentId}) and the
 * document it replaces ({@code replaces}: an earlier {@code documentId} or file name of the same contract); both are
 * optional and only steer version recognition, never refuse anything.
 */
public record WatchedFolderDocument(String fileName, String mimeType, UploadContent content, String sourceDocumentId,
                                    String replaces) {
    public WatchedFolderDocument {
        Objects.requireNonNull(fileName); Objects.requireNonNull(mimeType); Objects.requireNonNull(content);
        sourceDocumentId = blankToNull(sourceDocumentId);
        replaces = blankToNull(replaces);
    }

    public WatchedFolderDocument(String fileName, String mimeType, UploadContent content) {
        this(fileName, mimeType, content, null, null);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
