package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.PdfValueBoxesPort;
import com.securedoc.platform.domain.casefield.check.LooseValues;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Task 0156 (D20): finds a value on one page of a PDF (the case's redacted copy, whose scans keep a text layer) with
 * PDFBox's text positions, and returns its boxes, one per printed line it covers. The value is matched with
 * {@link LooseValues} (letters and digits only, pieces joined, OCR look-alikes the same), exactly. A failure is logged by
 * type only; the value never.
 */
@Component
public class PdfBoxValueBoxesAdapter implements PdfValueBoxesPort {

    private static final Logger log = LoggerFactory.getLogger(PdfBoxValueBoxesAdapter.class);

    @Override
    public List<Box> find(InputStream pdf, int pageNumber, String value) {
        String target = LooseValues.normalized(value);
        if (target.length() < 4 || pageNumber < 1) return List.of();
        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(pdf, "lexavault-fieldcheck-")) {
            if (pageNumber > staged.document().getNumberOfPages()) return List.of();
            Positions positions = new Positions();
            positions.setStartPage(pageNumber);
            positions.setEndPage(pageNumber);
            positions.writeText(staged.document(), new StringWriter());
            return positions.boxes(target);
        } catch (IOException | RuntimeException unread) {
            log.info("FIELD_CHECK_MARKS_UNREAD exceptionType={}", unread.getClass().getSimpleName());
            return List.of();
        }
    }

    /** The page's characters in reading order, each with its position (a space between runs and lines). */
    static final class Positions extends PDFTextStripper {
        private final StringBuilder text = new StringBuilder();
        private final List<TextPosition> at = new ArrayList<>();

        Positions() throws IOException {
            setSortByPosition(true);
        }

        @Override
        protected void writeString(String string, List<TextPosition> textPositions) {
            for (TextPosition p : textPositions) {
                String unicode = p.getUnicode();
                if (unicode == null || unicode.isEmpty()) continue;
                for (char c : unicode.toCharArray()) {
                    text.append(c);
                    at.add(p);
                }
            }
            text.append(' ');
            at.add(null);
        }

        @Override
        protected void writeLineSeparator() {
            text.append('\n');
            at.add(null);
        }

        List<Box> boxes(String target) {
            List<Box> out = new ArrayList<>();
            for (LooseValues.Place place : LooseValues.places(text.toString(), Set.of(target), 0)) {
                if (place.different() != 0) continue;
                List<TextPosition> line = new ArrayList<>();
                for (int i = place.start(); i < place.end(); i++) {
                    TextPosition p = at.get(i);
                    if (p == null) continue;
                    if (!line.isEmpty() && Math.abs(line.getLast().getYDirAdj() - p.getYDirAdj()) > p.getHeightDir()) {
                        out.add(box(line));
                        line = new ArrayList<>();
                    }
                    line.add(p);
                }
                if (!line.isEmpty()) out.add(box(line));
            }
            return out;
        }

        private static Box box(List<TextPosition> line) {
            double pageWidth = line.getFirst().getPageWidth();
            double pageHeight = line.getFirst().getPageHeight();
            double left = Double.MAX_VALUE, right = 0, top = Double.MAX_VALUE, bottom = 0;
            for (TextPosition p : line) {
                double height = Math.max(p.getHeightDir(), p.getFontSizeInPt() * 0.7);
                left = Math.min(left, p.getXDirAdj());
                right = Math.max(right, p.getXDirAdj() + p.getWidthDirAdj());
                top = Math.min(top, p.getYDirAdj() - height);
                bottom = Math.max(bottom, p.getYDirAdj());
            }
            // A little room round the value, so the mark does not cut the print.
            double pad = 2;
            return new Box(clamp((left - pad) / pageWidth), clamp((top - pad) / pageHeight),
                    clamp((right - left + 2 * pad) / pageWidth), clamp((bottom - top + 2 * pad) / pageHeight));
        }

        private static double clamp(double v) {
            return Math.max(0, Math.min(1, v));
        }
    }
}
