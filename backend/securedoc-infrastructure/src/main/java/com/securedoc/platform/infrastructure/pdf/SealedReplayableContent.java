package com.securedoc.platform.infrastructure.pdf;

import com.securedoc.platform.application.port.out.ReplayableContent;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Content kept in a {@link SealedWorkFile} (encrypted in the work folder, the key only in memory), read back as often
 * as needed; closing it deletes the file and forgets the key.
 */
public final class SealedReplayableContent implements ReplayableContent {
    private final SealedWorkFile file;
    private final long contentLength;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private SealedReplayableContent(SealedWorkFile file, long contentLength) {
        this.file = Objects.requireNonNull(file);
        this.contentLength = contentLength;
    }

    /** Takes {@code file} over; an empty one is refused and deleted. */
    public static SealedReplayableContent owned(SealedWorkFile file, long contentLength) {
        Objects.requireNonNull(file);
        if (contentLength <= 0) {
            file.close();
            throw new IllegalArgumentException("Generated PDF content must not be empty");
        }
        return new SealedReplayableContent(file, contentLength);
    }

    @Override
    public InputStream openStream() {
        if (closed.get()) {
            throw new IllegalStateException("Replayable content is already closed");
        }
        try {
            return file.openInput();
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to open temporary PDF content", e);
        }
    }

    @Override
    public long contentLength() {
        return contentLength;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) file.close();
    }

    /** Test seam: the encrypted file. */
    SealedWorkFile file() {
        return file;
    }
}
