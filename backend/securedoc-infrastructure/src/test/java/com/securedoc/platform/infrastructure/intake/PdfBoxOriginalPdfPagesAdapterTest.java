package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.port.out.OriginalPdfPagesPort.Problem;
import com.securedoc.platform.application.port.out.OriginalPdfPagesPort.Result;
import com.securedoc.platform.domain.document.Page;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0151: whether a kept original can be redacted by hand is decided by the file alone. */
class PdfBoxOriginalPdfPagesAdapterTest {

    private final PdfBoxOriginalPdfPagesAdapter adapter = new PdfBoxOriginalPdfPagesAdapter();

    @Test
    void aReadablePdfGivesItsPagesMeasuredAsTextExtractionMeasuresThem() throws Exception {
        Result read = adapter.read(new ByteArrayInputStream(pdf(List.of(PDRectangle.LETTER, PDRectangle.A4), null)));
        assertTrue(read.opens());
        assertEquals(List.of(Page.of(1, 612, 792), Page.of(2, 595, 842)), read.pages());
    }

    @Test
    void aDamagedFileIsDamaged() {
        Result read = adapter.read(new ByteArrayInputStream("%PDF-1.7 not really a pdf".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(read.opens());
        assertEquals(Problem.DAMAGED, read.problem());
        assertTrue(read.pages().isEmpty());
    }

    @Test
    void aPasswordProtectedFileIsSaidToBePasswordProtected() throws Exception {
        Result read = adapter.read(new ByteArrayInputStream(pdf(List.of(PDRectangle.LETTER), "user-secret")));
        assertEquals(Problem.PASSWORD_PROTECTED, read.problem());
    }

    @Test
    void aFileWithNoPagesHasNoPages() throws Exception {
        Result read = adapter.read(new ByteArrayInputStream(pdf(List.of(), null)));
        assertEquals(Problem.NO_PAGES, read.problem());
    }

    private static byte[] pdf(List<PDRectangle> sizes, String userPassword) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (PDRectangle size : sizes) document.addPage(new PDPage(size));
            if (userPassword != null) {
                StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-secret", userPassword, new AccessPermission());
                policy.setEncryptionKeyLength(128);
                document.protect(policy);
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}
