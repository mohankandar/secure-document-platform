package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.VerificationResult;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0300: a turned copy of a covered value left in the output stops the document (made-up values only). */
class TurnedTextVerificationTest {

    private static final String SSN = "412-55-7531";

    /** An output page whose upright copy was covered (gone), with a turned margin copy left; the copies interleave. */
    private static byte[] output() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 11);
                cs.newLineAtOffset(72, 600);
                cs.showText("Social Security Number [covered]");
                cs.endText();
                // The turned note, drawn one character at a time, between other upright text (as some writers do).
                String note = "SSN " + SSN;
                for (int i = 0; i < note.length(); i++) {
                    cs.beginText();
                    cs.setFont(font, 8);
                    cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(90), 40, 200 + i * 5f));
                    cs.showText(note.substring(i, i + 1));
                    cs.endText();
                    cs.beginText();
                    cs.setFont(font, 11);
                    cs.newLineAtOffset(72, 500 - i * 14f);
                    cs.showText("Line " + (char) ('A' + i));
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static VerificationResult verify(boolean turned) throws Exception {
        return new PdfBoxRedactionVerificationAdapter().withTurnedText(turned)
                .verify(new ByteArrayInputStream(output()), 1, List.of(), false, RedactedValues.of(List.of(SSN)));
    }

    @Test
    void onTheTurnedCopyIsFoundAndTheDocumentStops() throws Exception {
        VerificationResult on = verify(true);
        assertFalse(on.safe(), "a turned copy of a covered value is in the output text");
    }

    @Test
    void offTheInterleavedTurnedCopyIsNotFound_theLeakPath() throws Exception {
        assertTrue(verify(false).safe(), "as before 0300: the turned characters are split between other lines");
    }
}
