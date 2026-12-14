package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.IdBarcodePort;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Task 0375: the ID pages drawn in memory at about 300 dpi of a letter page (the long side the final check decodes at,
 * task 0379), and their two-dimensional barcodes placed ({@link IdBarcodeRegions}). Nothing is written or kept.
 */
@Component
public class PdfIdBarcodeAdapter implements IdBarcodePort {

    /** About 300 dpi of a letter page, as the final check's decode: what it can still read, this places. */
    static final int LONG_SIDE = 3300;

    @Override
    public Map<Integer, List<Region>> regions(InputStream pdf, Set<Integer> pages) throws IOException {
        Map<Integer, List<Region>> found = new TreeMap<>();
        if (pages.isEmpty()) return found;
        try (PdfBoxTempFileSupport.StagedPdf staged =
                     PdfBoxTextExtractionAdapter.stageForProcessing(pdf, "lexavault-id-barcode-")) {
            PDDocument document = staged.document();
            PDFRenderer renderer = new PDFRenderer(document);
            for (int page : new java.util.TreeSet<>(pages)) {
                if (page < 1 || page > document.getNumberOfPages()) {
                    throw new IOException("The document has no page " + page);
                }
                PDRectangle box = document.getPage(page - 1).getCropBox();
                float longPoints = Math.max(1f, Math.max(box.getWidth(), box.getHeight()));
                BufferedImage image = renderer.renderImageWithDPI(page - 1, LONG_SIDE * 72f / longPoints,
                        ImageType.GRAY);
                try {
                    found.put(page, List.copyOf(IdBarcodeRegions.find(image)));
                } finally {
                    image.flush();
                }
            }
        }
        return found;
    }
}
