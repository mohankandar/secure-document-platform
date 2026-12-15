package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.PdfRedactionPort.Quad;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T37: a turned cover is burnt as its own shape (the upright box's corners stay the page's own) and the verification
 * accepts it by sampling inside that shape.
 */
class TurnedCardCoverBurnTest {

    /** A band at about 10 degrees across the box (0.2, 0.3)-(0.5, 0.36). */
    private static final Quad BAND = new Quad(0.20, 0.30, 0.50, 0.34, 0.50, 0.36, 0.20, 0.32);

    private static byte[] blankPage() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.LETTER));
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static boolean dark(BufferedImage img, double x, double y) {
        int rgb = img.getRGB((int) (x * img.getWidth()), (int) (y * img.getHeight()));
        return ((rgb >> 16) & 0xFF) < 60 && ((rgb >> 8) & 0xFF) < 60 && (rgb & 0xFF) < 60;
    }

    @Test
    void aTurnedCoverIsBurntAsItsShapeAndPassesVerification() throws Exception {
        RedactionTarget turned = new RedactionTarget(1, 0.2, 0.3, 0.3, 0.06).turnedTo(BAND);
        RedactionOutput output = new PdfBoxBurnFlatRedactionAdapter()
                .redact(new ByteArrayInputStream(blankPage()), List.of(turned));
        byte[] pdf;
        try (InputStream in = output.redactedPdfContent().openStream()) {
            pdf = in.readAllBytes();
        } finally {
            output.redactedPdfContent().close();
        }

        BufferedImage img;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            img = new PDFRenderer(doc).renderImageWithDPI(0, 100);
        }
        assertTrue(dark(img, 0.35, 0.33), "the band's middle is black");
        assertTrue(dark(img, 0.22, 0.31), "near its high left end, on the band");
        assertFalse(dark(img, 0.21, 0.355), "the upright box's lower-left corner stays white");
        assertFalse(dark(img, 0.49, 0.305), "the upright box's upper-right corner stays white");

        assertTrue(new PdfBoxRedactionVerificationAdapter()
                .verify(new ByteArrayInputStream(pdf), 1, List.of(turned), false, RedactedValues.none()).safe(),
                "the verification samples inside the turned shape");
    }
}
