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

    /**
     * Less letter ink than this (pixels at {@link PageRouter#INK_DPI}, read and unread together, about two lines of
     * type) and the check cannot weigh the page's reading: on a faint page thin grey type barely reaches the ink level,
     * and a few letter-shaped specks would decide the share. Such a page has no share, as if its ink was not checked.
     */
    static final long MIN_LETTER_INK = 300;

    private FieldInk() {
    }

    /**
     * The page's letter ink: the ink of the letter-shaped marks in the unexplained regions (unread), and the ink inside
     * the read words' boxes (read), both with form lines and table rules taken out (a rule or a scanner streak through a
     * read word is not that word's ink). Counting only letter-shaped marks leaves out slanted rules, scan edges and
     * shading, which on a skewed scan make large unexplained boxes with no letters in them; letters broken by stripes or
     * marks still count, because they are what the reader failed to read.
     */
    record LetterInk(long unread, long read) {
        long all() {
            return unread + read;
        }

        /** How much of the letter ink no read word explains, 0 to 1; NaN with less than {@link #MIN_LETTER_INK}. */
        double unreadShare() {
            return all() < MIN_LETTER_INK ? Double.NaN : unread / (double) all();
        }
    }

    static LetterInk letterInk(BufferedImage gray, List<PageRouter.Word> explaining, List<PageRouter.Ink> inks) {
        return letterInk(PageRouter.inkWithoutLines(gray), explaining, inks);
    }

    /** @param ink the page's ink with lines taken out ({@link PageRouter#inkWithoutLines}); not changed */
    static LetterInk letterInk(boolean[][] ink, List<PageRouter.Word> explaining, List<PageRouter.Ink> inks) {
        long unread = 0;
        for (PageRouter.Ink region : inks) unread += region.letterPixels();
        long read = 0;
        int h = ink.length, w = h == 0 ? 0 : ink[0].length;
        boolean[][] counted = new boolean[h][w];
        for (PageRouter.Word word : explaining) {
            int x0 = Math.max(0, (int) Math.floor(word.left() * w)), y0 = Math.max(0, (int) Math.floor(word.top() * h));
            int x1 = Math.min(w, (int) Math.ceil((word.left() + word.width()) * w));
            int y1 = Math.min(h, (int) Math.ceil((word.top() + word.height()) * h));
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    // Overlapping word boxes count their shared ink once.
                    if (ink[y][x] && !counted[y][x]) {
                        counted[y][x] = true;
                        read++;
                    }
                }
            }
        }
        return new LetterInk(unread, read);
    }

    /**
     * What the ink check found on a page.
     *
     * @param regions each unexplained-ink region, and one {@link VisualRegionType#INK_CHECKED} region over the whole
     *                page; none when the check could not be made or found too many regions (then the field guard knows
     *                nothing about the ink)
     * @param unreadLetterShare {@link LetterInk#unreadShare}; null when the check could not be made or the page holds
     *                          too little letter ink to weigh
     * @param letterInk         the page's letter ink, read and unread (pixels); 0 when the check could not be made
     */
    record Check(List<VisualRegion> regions, Double unreadLetterShare, long letterInk) {
        static final Check NOT_MADE = new Check(List.of(), null, 0);
    }

    /** @param gray the page at {@link PageRouter#INK_DPI}, grey */
    static Check check(BufferedImage gray, OcrPort.OcrPageOutput ocr) {
        if (gray == null || gray.getWidth() <= 0 || gray.getHeight() <= 0 || ocr == null) return Check.NOT_MADE;
        try {
            List<PageRouter.Word> explaining = new ArrayList<>();
            for (OcrPort.OcrTextSpan span : ocr.spans()) {
                if (span.startOffset() < 0 || span.endOffset() > ocr.text().length()
                        || span.endOffset() <= span.startOffset()) continue;
                PageRouter.Word word = new PageRouter.Word(ocr.text().substring(span.startOffset(), span.endOffset()),
                        span.left(), span.top(), span.width(), span.height(), span.confidence());
                if (PageRouter.explains(word)) explaining.add(word);
            }
            // One line removal (a full-page pass) serves both the regions and the letter share.
            boolean[][] lineFree = PageRouter.inkWithoutLines(gray);
            List<PageRouter.Ink> inks = PageRouter.inkRegions(lineFree, explaining, List.of());
            LetterInk letterInk = letterInk(lineFree, explaining, inks);
            double share = letterInk.unreadShare();
            // The letter share still counts on a page with many regions: a heavily streaked page is the one it is for.
            Double letters = Double.isNaN(share) ? null : share;
            if (inks.size() > MAX_REGIONS) return new Check(List.of(), letters, letterInk.all());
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
            return new Check(regions, letters, letterInk.all());
        } finally {
            gray.flush();
        }
    }
}
