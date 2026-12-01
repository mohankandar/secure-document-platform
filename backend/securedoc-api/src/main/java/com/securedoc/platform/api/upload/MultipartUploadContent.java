package com.securedoc.platform.api.upload;

import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.infrastructure.pdf.SealedWorkFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * API-layer implementation of UploadContent backed by a working copy, so openStream() can be called multiple times.
 * This is the production upload path (New case upload and the push API).
 *
 * <p>Task 0144 (REGISTER LV-002): the copy is a {@link SealedWorkFile} in the work folder, encrypted with a key held in
 * memory only, and it is removed on close; a copy that fails leaves nothing behind.
 */
public final class MultipartUploadContent implements UploadContent, AutoCloseable {

    private final SealedWorkFile copy;
    private final long contentLength;

    private MultipartUploadContent(SealedWorkFile copy, long contentLength) {
        this.copy = copy;
        this.contentLength = contentLength;
    }

    /**
     * Creates an UploadContent from a MultipartFile by copying it to a sealed working copy.
     */
    public static MultipartUploadContent from(MultipartFile file) {
        Objects.requireNonNull(file, "MultipartFile must not be null");
        SealedWorkFile copy = null;
        try {
            copy = SealedWorkFile.create("securedoc-upload-");
            try (InputStream in = file.getInputStream()) {
                copy.write(in);
            }
            return new MultipartUploadContent(copy, file.getSize());
        } catch (IOException | RuntimeException e) {
            if (copy != null) copy.close();
            if (e instanceof RuntimeException runtime) throw runtime;
            throw new UncheckedIOException("Failed to buffer upload content", (IOException) e);
        }
    }

    @Override
    public InputStream openStream() {
        try {
            return copy.openInput();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to open upload content stream", e);
        }
    }

    @Override
    public long contentLength() {
        return contentLength;
    }

    /** Test seam: where the encrypted copy is. */
    Path copyPath() {
        return copy.path();
    }

    @Override
    public void close() {
        copy.close();
    }
}
