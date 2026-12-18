package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A cover of a few pixels (a field guard's box on a handwritten form, 0.5% of the page each way) is drawn so that it
 * still covers when the check reads the page at a lower resolution: drawn outward, never rounded inward.
 */
class SmallCoverBurnTest {

    private static byte[] blankPage() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.LETTER));
            doc.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void aCoverOfAFewPixelsStillCoversWhenChecked() throws Exception {
        RedactionTarget small = new RedactionTarget(1, 0.3209, 0.1622, 0.0051, 0.0048);
        RedactionTarget beside = new RedactionTarget(1, 0.3200, 0.1660, 0.1760, 0.0340);
        List<RedactionTarget> targets = List.of(small, beside);
        RedactionOutput output = new PdfBoxBurnFlatRedactionAdapter()
                .redact(new ByteArrayInputStream(blankPage()), targets);
        byte[] pdf;
        try (InputStream in = output.redactedPdfContent().openStream()) {
            pdf = in.readAllBytes();
        } finally {
            output.redactedPdfContent().close();
        }
        var result = new PdfBoxRedactionVerificationAdapter()
                .verify(new ByteArrayInputStream(pdf), 1, targets, false, RedactedValues.none());
        assertTrue(result.safe(), result.failureCode() + " covered " + result.coveredRedactionCount() + " of 2");
    }

    @Test
    void manySmallCoversAtOtherPlacesAllCover() throws Exception {
        List<RedactionTarget> targets = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            targets.add(new RedactionTarget(1, 0.05 + i * 0.0213, 0.05 + i * 0.0197, 0.004 + (i % 4) * 0.001,
                    0.004 + (i % 3) * 0.001));
        }
        RedactionOutput output = new PdfBoxBurnFlatRedactionAdapter()
                .redact(new ByteArrayInputStream(blankPage()), targets);
        byte[] pdf;
        try (InputStream in = output.redactedPdfContent().openStream()) {
            pdf = in.readAllBytes();
        } finally {
            output.redactedPdfContent().close();
        }
        var result = new PdfBoxRedactionVerificationAdapter()
                .verify(new ByteArrayInputStream(pdf), 1, targets, false, RedactedValues.none());
        assertTrue(result.safe(), result.failureCode() + " covered " + result.coveredRedactionCount() + " of 40");
    }
}
