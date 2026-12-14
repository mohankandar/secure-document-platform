package com.securedoc.platform.infrastructure.redaction;

import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.List;

/**
 * A page's drawing: all its content streams, in order, each read on its own.
 *
 * <p>Task 0155: never {@code PDPage.getContents()}. In PDFBox 3.0.2 it stops at 16384 bytes when a page has several
 * content streams (it logs "read() returns -1" and the rest is missing). A redacted page with its text layer and a
 * test mark has three streams, so a check or clean-up that read it that way saw only part of the page.
 * Task 0157: PDFBox 3.0.8 fixes it at the source; this class stays so a downgrade can't bring the fault back.
 */
final class PageContent {
    private PageContent() {}

    /** The page's content streams joined with a line break, as PDF readers do. Empty when the page has none. */
    static byte[] bytes(PDPage page) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        Iterator<PDStream> streams = page.getContentStreams();
        boolean first = true;
        while (streams.hasNext()) {
            PDStream stream = streams.next();
            if (!first) all.write('\n');
            first = false;
            try (InputStream in = stream.createInputStream()) {
                in.transferTo(all);
            }
        }
        return all.toByteArray();
    }

    /** The page's drawing operators and operands. */
    static List<Object> tokens(PDPage page) throws IOException {
        return new PDFStreamParser(bytes(page)).parse();
    }
}
