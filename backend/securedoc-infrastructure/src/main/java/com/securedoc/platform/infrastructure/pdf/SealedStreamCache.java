package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.io.RandomAccess;
import org.apache.pdfbox.io.RandomAccessStreamCache;

import java.util.ArrayList;
import java.util.List;

/**
 * PDFBox's scratch store for an open document (decoded streams, a document being built): each buffer is a
 * {@link SealedRandomAccess}, so nothing of it is on disk in plain. Closing the document closes every buffer.
 */
final class SealedStreamCache implements RandomAccessStreamCache {

    private final List<SealedRandomAccess> buffers = new ArrayList<>();
    private boolean closed;

    @Override
    public synchronized RandomAccess createBuffer() {
        if (closed) throw new IllegalStateException("The scratch store is closed");
        SealedRandomAccess buffer = SealedRandomAccess.create("lexavault-pdf-scratch-");
        buffers.add(buffer);
        return buffer;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        buffers.forEach(SealedRandomAccess::close);
        buffers.clear();
    }
}
