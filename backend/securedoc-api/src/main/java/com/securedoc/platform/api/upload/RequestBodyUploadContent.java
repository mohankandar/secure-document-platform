package com.securedoc.platform.api.upload;

import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.infrastructure.pdf.SealedWorkFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * Repeatable, disk-backed UploadContent for large raw request bodies.
 *
 * <p>The request is streamed to a temp file with a hard byte ceiling, so scanner packages do not
 * depend on servlet multipart limits and are never buffered wholesale in JVM memory.</p>
 *
 * <p>Task 0144 (REGISTER LV-002): the copy is a {@link SealedWorkFile} in the work folder, encrypted with a key held in
 * memory only, and removed on close or on any failure.</p>
 */
public final class RequestBodyUploadContent implements UploadContent, AutoCloseable {
    private final SealedWorkFile copy;
    private final long contentLength;

    private RequestBodyUploadContent(SealedWorkFile copy, long contentLength) {
        this.copy = copy;
        this.contentLength = contentLength;
    }

    public static RequestBodyUploadContent from(InputStream input, long declaredLength, long maxBytes) {
        if (maxBytes < 1) throw new IllegalArgumentException("Maximum upload size must be positive");
        if (declaredLength > maxBytes) throw new IllegalArgumentException("Upload exceeds absolute scanner intake size limit");
        SealedWorkFile temp = null;
        try {
            temp = SealedWorkFile.create("securedoc-scanner-upload-");
            long total = 0;
            byte[] buffer = new byte[1024 * 1024];
            try (var output = temp.openOutput()) {
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) throw new IllegalArgumentException("Upload exceeds absolute scanner intake size limit");
                    output.write(buffer, 0, read);
                }
                output.flush();
            }
            if (declaredLength >= 0 && declaredLength != total) {
                throw new IllegalArgumentException("Scanner upload content length did not match the request body");
            }
            return new RequestBodyUploadContent(temp, total);
        } catch (RuntimeException ex) {
            deleteQuietly(temp);
            throw ex;
        } catch (IOException ex) {
            deleteQuietly(temp);
            throw new UncheckedIOException("Failed to spool scanner upload", ex);
        }
    }

    @Override
    public InputStream openStream() {
        try {
            return copy.openInput();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to open scanner upload", ex);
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

    private static void deleteQuietly(SealedWorkFile copy) {
        if (copy != null) copy.close();
    }
}
