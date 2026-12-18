package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDMetadata;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

/** A made-up PDF of several pages of the work files' page size, so a staged copy of it is written to disk. */
final class LargeTestPdf {

    private LargeTestPdf() {
    }

    static byte[] bytes() throws IOException {
        byte[] noise = new byte[8 * SealedRandomAccess.PAGE];
        new Random(7).nextBytes(noise);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.getDocumentCatalog().setMetadata(new PDMetadata(doc, new ByteArrayInputStream(noise)));
            doc.save(out);
            return out.toByteArray();
        }
    }
}
