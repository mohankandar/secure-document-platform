package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.CoveredCharacters;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOptions;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A covered value printed a second time elsewhere on its page is covered there too, when the reading of the redacted
 * page still shows it. A stand-in reading; made-up values only.
 */
class StillReadableBurnTest {

    private static final String VALUE = "AB1234567";

    /** Shows the value once at (0.60, 0.60) until that place is dark; counts its calls. */
    private static final class CopyThenCovered implements OcrPort {
        int calls;
        final boolean showsCopy;

        CopyThenCovered(boolean showsCopy) {
            this.showsCopy = showsCopy;
        }

        @Override
        public OcrPageOutput recognize(OcrPageInput input) {
            calls++;
            if (!showsCopy || dark(input)) return new OcrPageOutput("other words", List.of(
                    new OcrTextSpan(0, 5, 0.1, 0.8, 0.05, 0.02, 0.9)), 0.9);
            String text = "ID " + VALUE;
            return new OcrPageOutput(text, List.of(new OcrTextSpan(0, 2, 0.55, 0.60, 0.03, 0.02, 0.9),
                    new OcrTextSpan(3, text.length(), 0.60, 0.60, 0.10, 0.02, 0.9)), 0.9);
        }

        private static boolean dark(OcrPageInput input) {
            try {
                BufferedImage image = javax.imageio.ImageIO.read(new ByteArrayInputStream(input.imageBytes()));
                int rgb = image.getRGB((int) (0.65 * image.getWidth()), (int) (0.61 * image.getHeight()));
                return (rgb & 0xff) < 60;
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static byte[] blankPage() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.LETTER));
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** The finished page, and the copy's count of covers. */
    private record Burned(BufferedImage page, int covers) {
    }

    private static BufferedImage burn(OcrPort ocr, boolean searchable) throws Exception {
        return burned(ocr, searchable).page();
    }

    private static Burned burned(OcrPort ocr, boolean searchable) throws Exception {
        RedactionTarget found = new RedactionTarget(1, 0.10, 0.10, 0.20, 0.02, null, new CoveredCharacters(VALUE));
        RedactionOutput output = new PdfBoxBurnFlatRedactionAdapter(ocr)
                .redact(new ByteArrayInputStream(blankPage()), List.of(found), new RedactionOptions(searchable));
        byte[] pdf;
        try (InputStream in = output.redactedPdfContent().openStream()) {
            pdf = in.readAllBytes();
        } finally {
            output.redactedPdfContent().close();
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertEquals(1, output.redactionsApplied(), "the asked cover, as the service holds it to its targets");
            return new Burned(new PDFRenderer(doc).renderImageWithDPI(0, 72), output.coversDrawn());
        }
    }

    private static boolean darkAt(BufferedImage image, double x, double y) {
        return (image.getRGB((int) (x * image.getWidth()), (int) (y * image.getHeight())) & 0xff) < 60;
    }

    @Test
    void aSecondCopyStillReadableIsCoveredAndTheTextLayerIsReadFromTheFinishedImage() throws Exception {
        CopyThenCovered ocr = new CopyThenCovered(true);
        Burned burned = burned(ocr, true);
        BufferedImage page = burned.page();

        assertTrue(darkAt(page, 0.15, 0.11), "the found value's cover");
        assertEquals(2, burned.covers(), "the copy's count holds the found cover and the copy's");
        assertTrue(darkAt(page, 0.65, 0.61), "the copy's cover");
        assertFalse(darkAt(page, 0.56, 0.61), "the word beside it stays");
        assertEquals(2, ocr.calls, "read once to look, once more after the copy's cover; the text layer uses that");
    }

    @Test
    void withNoCopyNothingElseIsCoveredAndThePageIsReadOnce() throws Exception {
        CopyThenCovered ocr = new CopyThenCovered(false);
        Burned burned = burned(ocr, true);
        BufferedImage page = burned.page();
        assertEquals(1, burned.covers());

        assertTrue(darkAt(page, 0.15, 0.11));
        assertFalse(darkAt(page, 0.65, 0.61));
        assertEquals(1, ocr.calls);
    }

    @Test
    void anImageOnlyCopyIsLookedAtToo() throws Exception {
        CopyThenCovered ocr = new CopyThenCovered(true);
        BufferedImage page = burn(ocr, false);

        assertTrue(darkAt(page, 0.65, 0.61), "the copy's cover, with no text layer");
    }
}
