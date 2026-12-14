package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.PdfValueBoxesPort.Box;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0156 (D20): the found value is highlighted where it is printed on the page. A made-up page: the value printed
 * with dashes after its label, 72 points from the left and 100 from the top of a Letter page.
 */
class PdfBoxValueBoxesAdapterTest {

    private final PdfBoxValueBoxesAdapter adapter = new PdfBoxValueBoxesAdapter();

    @Test
    void theValueIsFoundWhereItIsPrintedWhateverItsSeparators() throws IOException {
        byte[] pdf = pdf("Contract No. 6100-5022-3891", "Member Number: 14893822130");
        List<Box> boxes = adapter.find(new ByteArrayInputStream(pdf), 1, "610050223891");
        assertEquals(1, boxes.size());
        Box box = boxes.getFirst();
        double top = 100 / 792.0;
        assertTrue(box.top() < top && box.top() + box.height() > top, "on the first line: " + box);
        assertTrue(box.left() > 0.15 && box.left() < 0.35, "after the label: " + box);
        assertTrue(box.width() > 0.05 && box.width() < 0.4, "the value's width: " + box);
    }

    @Test
    void aValueSplitInTwoByOcrIsFoundAsOne() throws IOException {
        byte[] pdf = pdf("Contract No. 6100-5022-3891", "Member Number: 148936221 30");
        assertEquals(1, adapter.find(new ByteArrayInputStream(pdf), 1, "148936221 30").size());
    }

    @Test
    void nothingIsFoundForAValueNotOnThePageOrAPageThatIsNotThere() throws IOException {
        byte[] pdf = pdf("Contract No. 6100-5022-3891");
        assertTrue(adapter.find(new ByteArrayInputStream(pdf), 1, "610050223890").isEmpty(), "one digit off is not it");
        assertTrue(adapter.find(new ByteArrayInputStream(pdf), 2, "610050223891").isEmpty());
        assertTrue(adapter.find(new ByteArrayInputStream("not a pdf".getBytes()), 1, "610050223891").isEmpty());
    }

    private static byte[] pdf(String... lines) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.LETTER);
            document.addPage(page);
            try (PDPageContentStream text = new PDPageContentStream(document, page)) {
                text.beginText();
                text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                text.newLineAtOffset(72, 792 - 100);
                for (String line : lines) {
                    text.showText(line);
                    text.newLineAtOffset(0, -20);
                }
                text.endText();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }
}
