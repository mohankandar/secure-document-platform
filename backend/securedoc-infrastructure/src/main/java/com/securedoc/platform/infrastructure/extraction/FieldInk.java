package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * E6 (owner, after task 0164): where an OCR page holds ink that no OCR word explains, so the field guard can tell a
 * truly blank field from marks OCR could not read. The same ink check the page routing uses ({@link
 * PageRouter#inkRegions}: form lines and table rules removed; every OCR word with a letter or digit explains its ink,
 * however unsure OCR was). Geometry only (page shares): no pixels and no text are kept or logged.
 */
final class FieldInk {

    /** More regions than this and the page is not a form with blank fields; the guard then holds as before. */
    static final int MAX_REGIONS = 256;

    private FieldInk() {
    }

    /**
     * @param gray the page at {@link PageRouter#INK_DPI}, grey
     * @return each unexplained-ink region, and one {@link VisualRegionType#INK_CHECKED} region over the whole page; none
     *         when the check could not be made (then nothing is known about the ink)
     */
    static List<VisualRegion> regions(BufferedImage gray, OcrPort.OcrPageOutput ocr) {
        if (gray == null || gray.getWidth() <= 0 || gray.getHeight() <= 0 || ocr == null) return List.of();
        try {
            List<PageRouter.Word> explaining = new ArrayList<>();
            for (OcrPort.OcrTextSpan span : ocr.spans()) {
                if (span.startOffset() < 0 || span.endOffset() > ocr.text().length()
                        || span.endOffset() <= span.startOffset()) continue;
                PageRouter.Word word = new PageRouter.Word(ocr.text().substring(span.startOffset(), span.endOffset()),
                        span.left(), span.top(), span.width(), span.height(), span.confidence());
                if (PageRouter.explains(word)) explaining.add(word);
            }
            List<PageRouter.Ink> inks = PageRouter.inkRegions(gray, explaining, List.of());
            if (inks.size() > MAX_REGIONS) return List.of();
            List<VisualRegion> regions = new ArrayList<>(inks.size() + 1);
            for (PageRouter.Ink ink : inks) {
                double[] b = ink.box();
                // Its last cell may reach past the page's edge.
                double left = Math.max(0, Math.min(1, b[0])), top = Math.max(0, Math.min(1, b[1]));
                double width = Math.min(b[2], 1 - left), height = Math.min(b[3], 1 - top);
                if (width <= 0 || height <= 0) continue;
                regions.add(new VisualRegion(VisualRegionType.UNEXPLAINED_INK, left, top, width, height, 1.0));
            }
            regions.add(new VisualRegion(VisualRegionType.INK_CHECKED, 0, 0, 1, 1, 1.0));
            return regions;
        } finally {
            gray.flush();
        }
    }
}
