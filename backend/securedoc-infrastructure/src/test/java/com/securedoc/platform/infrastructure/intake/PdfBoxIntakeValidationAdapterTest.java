package com.securedoc.platform.infrastructure.intake;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.domain.error.LvErrorCode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Task 0023 #62: a password-protected PDF is told apart from a corrupt one; neither message holds content. */
class PdfBoxIntakeValidationAdapterTest {

    private final PdfBoxIntakeValidationAdapter adapter = new PdfBoxIntakeValidationAdapter();

    @Test
    void aReadablePdfGivesItsPageCount() throws Exception {
        assertEquals(2, adapter.inspect(new ByteArrayInputStream(pdf(2, null))).pageCount());
    }

    @Test
    void aFormThatIsOnlyXfaIsRefusedBeforeItIsTakenIn() throws Exception {
        for (byte[] xfaOnly : new byte[][] {xfaForm(false, false), xfaForm(true, true)}) {
            ValidationException refused = assertThrows(ValidationException.class,
                    () -> adapter.inspect(new ByteArrayInputStream(xfaOnly)));
            assertEquals(LvErrorCode.INT_054, refused.lvCode());
            assertEquals(PdfBoxIntakeValidationAdapter.XFA_ONLY, refused.getMessage());
        }
        assertEquals(1, adapter.inspect(new ByteArrayInputStream(xfaForm(true, false))).pageCount(),
                "a form with XFA and fields shown on its page is read by its fields");
    }

    @Test
    void aCorruptFileIsNotAReadablePdf() {
        ValidationException refused = assertThrows(ValidationException.class,
                () -> adapter.inspect(new ByteArrayInputStream("%PDF-1.4 Jane Doe truncated".getBytes())));
        assertEquals(PdfBoxIntakeValidationAdapter.NOT_READABLE, refused.getMessage());
        assertEquals(LvErrorCode.INT_008, refused.lvCode());
    }

    @Test
    void aPasswordProtectedPdfIsSaidToBePasswordProtected() throws Exception {
        ValidationException refused = assertThrows(ValidationException.class,
                () -> adapter.inspect(new ByteArrayInputStream(pdf(1, "open-sesame"))));
        assertEquals(PdfBoxIntakeValidationAdapter.PASSWORD_PROTECTED, refused.getMessage());
        assertEquals(LvErrorCode.INT_051, refused.lvCode(), "reported apart from a damaged PDF");
    }

    @Test
    void hardeningAFileThatOnlyLooksLikeAPdfIsNotAReadablePdf() throws Exception {
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(zip)) {
            out.putNextEntry(new ZipEntry("document.pdf"));
            out.write(pdf(1, null));
            out.closeEntry();
        }
        for (byte[] content : new byte[][] {zip.toByteArray(), "%PDF-1.7\n<html><body>a page</body></html>".getBytes(StandardCharsets.UTF_8),
                "MZ\u0090\u0000 not a document".getBytes(StandardCharsets.ISO_8859_1), new byte[64 * 1024]}) {
            ValidationException refused = assertThrows(ValidationException.class, () -> adapter.inspect(new ByteArrayInputStream(content)));
            assertEquals(PdfBoxIntakeValidationAdapter.NOT_READABLE, refused.getMessage());
        }
    }

    @Test
    void hardeningAPageLargerThanFiftyInchesOnASideIsRefused() throws Exception {
        // A0 (33.1 x 46.8 in) and ANSI E (34 x 44 in) drawings are taken.
        assertEquals(1, adapter.inspect(new ByteArrayInputStream(pdf(new PDRectangle(2384, 3370), 1f))).pageCount());
        assertEquals(1, adapter.inspect(new ByteArrayInputStream(pdf(new PDRectangle(3168, 2448), 1f))).pageCount());
        // Larger, also through the page's user unit, is refused before any page is drawn as a picture.
        for (byte[] big : new byte[][] {pdf(new PDRectangle(14400, 14400), 1f), pdf(new PDRectangle(612, 3700), 1f),
                pdf(new PDRectangle(612, 792), 10f)}) {
            ValidationException refused = assertThrows(ValidationException.class, () -> adapter.inspect(new ByteArrayInputStream(big)));
            assertEquals(PdfBoxIntakeValidationAdapter.PAGE_TOO_LARGE, refused.getMessage());
        }
    }

    @Test
    void hardeningAPageTreeThatPointsAtItselfIsRefusedQuickly() throws Exception {
        byte[] looped;
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            COSDictionary pages = document.getDocumentCatalog().getCOSObject().getCOSDictionary(COSName.PAGES);
            ((COSArray) pages.getDictionaryObject(COSName.KIDS)).add(pages);
            pages.setInt(COSName.COUNT, 2);
            document.save(out);
            looped = out.toByteArray();
        }
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            try {
                adapter.inspect(new ByteArrayInputStream(looped));
            } catch (ValidationException refused) {
                assertEquals(PdfBoxIntakeValidationAdapter.NOT_READABLE, refused.getMessage());
            }
        });
    }

    @Test
    void hardeningAHugelyCompressedPageIsInspectedQuickly() throws Exception {
        byte[] bomb;
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            PDStream content = new PDStream(document);
            try (OutputStream raw = content.createOutputStream(COSName.FLATE_DECODE)) {
                byte[] zeros = new byte[1024 * 1024];
                for (int i = 0; i < 512; i++) raw.write(zeros); // 512 MB when unpacked, about 0.5 MB packed
            }
            page.setContents(content);
            document.addPage(page);
            document.save(out);
            bomb = out.toByteArray();
        }
        assertTrue(bomb.length < 4 * 1024 * 1024, "packed " + bomb.length);
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertEquals(1, adapter.inspect(new ByteArrayInputStream(bomb)).pageCount()));
    }

    private static byte[] pdf(PDRectangle size, float userUnit) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(size);
            if (userUnit != 1f) page.setUserUnit(userUnit);
            document.addPage(page);
            document.save(out);
            return out.toByteArray();
        }
    }

    /** A one-page form with an XFA part; with a field shown on the page, or marked as made by the viewer. */
    private static byte[] xfaForm(boolean shownField, boolean madeByTheViewer) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            var form = new org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm(document);
            document.getDocumentCatalog().setAcroForm(form);
            form.getCOSObject().setString(COSName.XFA, "<xdp/>");
            if (shownField) {
                var field = new org.apache.pdfbox.pdmodel.interactive.form.PDTextField(form);
                field.setPartialName("name");
                var widget = field.getWidgets().get(0);
                widget.setRectangle(new PDRectangle(50, 700, 200, 20));
                widget.setPage(page);
                page.getAnnotations().add(widget);
                form.getFields().add(field);
            }
            if (madeByTheViewer) {
                document.getDocumentCatalog().getCOSObject().setBoolean(COSName.getPDFName("NeedsRendering"), true);
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] pdf(int pages, String userPassword) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) document.addPage(new PDPage());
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
