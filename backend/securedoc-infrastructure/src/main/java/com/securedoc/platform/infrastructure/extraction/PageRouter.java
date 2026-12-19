package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.DrawObject;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.contentstream.operator.state.SetGraphicsStateParameters;
import org.apache.pdfbox.contentstream.operator.state.SetMatrix;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Task 0064: the per-page routing checks of the vision benchmark (reports 0033 and 0040), moved into the product
 * with two additions, and with three thresholds tuned since (the constants below are the source of truth): a visually blank page is not a page OCR failed on, and a check that fails makes the
 * page a hard one. Each check is something that can be measured today, without a model:
 *
 * <ol>
 *   <li><b>Text layer</b>: PDFBox text of the page (non-blank characters), as the product reads it.</li>
 *   <li><b>OCR confidence</b>: the product's own {@code TesseractOcrAdapter} (same command, language, page
 *       segmentation mode and 220 dpi rendering as the product), mean word confidence. OCR runs when the page
 *       is a scan or has few text-layer characters; one word scored under 0.5 also counts (task 0164).</li>
 *   <li><b>Layer and image disagree</b>: on a scan that also has a text layer, the share of text-layer
 *       words (3+ letters) that OCR also read. Below 0.5 they disagree.</li>
 *   <li><b>Pictures (photo, ID, check)</b>: the page rendered at 72 dpi, cut into 12 x 12 pixel tiles. A tile is
 *       picture-like when more than 55% of it is not white and it is either coloured (mean saturation above
 *       0.05) or mostly mid-grey (more than 45% of pixels between 60 and 200). Connected picture tiles that
 *       cover at least 1.5% of the page are a picture region.</li>
 *   <li><b>Handwriting and signatures</b>: the page rendered at 100 dpi; ink is any pixel darker than 170.
 *       Ink explained by typed text is removed (text-layer glyph boxes on digital pages; on scans every OCR word
 *       holding a letter or digit, however sure OCR was of it: task 0164), and so are long straight lines (form
 *       lines, 40 px or more) and picture regions. What is left is grouped into regions (5 px cells, joined across
 *       2 cells). A region of at least 30 ink pixels, 8 px high and 15 px wide is unexplained ink. It counts as a
 *       <b>signature</b> when a signature label word ("Signature", "Initials", "Sign here", "DocuSigned by") sits on
 *       the same row to its left, just below it, or ("DocuSigned by") just above it, or when it lies in one of the
 *       PDF's own signature fields; otherwise as <b>handwriting</b>, but only when it has the shape of writing
 *       (task 0164, owner D7): letter-sized stroke marks, at least two of them or one long joined word, whatever other
 *       ink touches them. Specks, scan lines, fax texture, shading, stamps and boxes are not writing.</li>
 * </ol>
 */
final class PageRouter {

    static final double SCAN_COVERAGE = 0.85;

    static final int PICTURE_DPI = 72;
    static final int TILE = 12;
    static final int TILE_WHITE = 245;
    static final double TILE_NON_WHITE = 0.55;
    static final double TILE_SATURATION = 0.05;
    static final double TILE_MIDTONE = 0.45;
    static final double PICTURE_MIN_AREA = 0.015;

    static final int INK_DPI = 100;
    static final int INK_LEVEL = 170;
    static final int LINE_RUN = 40;
    static final int CELL = 5;
    static final int JOIN_CELLS = 2;
    static final int REGION_MIN_INK = 30;
    static final int REGION_MIN_HEIGHT = 8;
    static final int REGION_MIN_WIDTH = 15;

    /**
     * Task 0164 (owner D7): signature labels are whole words, never a word that only contains "sign" ("design",
     * "assign", "consignment") or "initial" ("initially").
     */
    private static final Set<String> SIGN_WORDS = Set.of("sign", "signs", "signed", "signature", "signatures",
            "initial", "initials", "initialed", "initialled", "docusigned");
    /** DocuSign prints "DocuSigned by:" above the signature it frames. */
    private static final String SIGNED_ABOVE = "docusigned";

    /** Task 0164: writing is made of letter-sized stroke marks (at 100 dpi). */
    static final int LETTER_MIN_HEIGHT = 5;
    static final int LETTER_MAX_HEIGHT = 45;
    static final double LETTER_MAX_ASPECT = 8;
    static final double LETTER_MIN_FILL = 0.08;
    static final double LETTER_MAX_FILL = 0.7;
    /** One joined mark at least this much wider than high is a written word on its own. */
    static final double JOINED_WORD_ASPECT = 2.5;
    // Task 0164 benchmark: no share of a region's ink is asked of its letter marks. A value touching table rules is a
    // small share of its region (19 of 220 px on a v6b credit form) and must still send the page to vision.

    /** Below this share of text-layer words found by OCR, layer and image disagree. */
    static final double LAYER_AGREEMENT_MIN = 0.5;
    /**
     * Task 0164 (benchmark, v6 and v6b): a word OCR scored under this could not really be read. On v6 three values
     * were delivered readable because OCR garbled them on a fast-path scan: a date of birth read as "Loess" (0.00), an
     * SSN read as 468-009-1917 (0.00) and one as 777-867-0933 (0.22). Such a word sends its page to the vision model
     * (LOW_OCR_CONFIDENCE), whatever the shape of its ink: fail closed. 0.5, under the 0.6 that used to leave a word's
     * ink unexplained; the survey's numbers per floor are in report 0164.
     */
    static final double UNREAD_WORD = 0.5;

    private static final Logger log = LoggerFactory.getLogger(PageRouter.class);

    private final OcrPort ocr;
    private final TesseractOcrProperties properties;

    PageRouter(OcrPort ocr, TesseractOcrProperties properties) {
        this.ocr = ocr;
        this.properties = properties;
    }

    /** Task 0164 (audit R10): the same "enough stored text" number as the text reading, from its setting. */
    int minNativeChars() {
        return Math.max(1, properties.getMinNativeCharacters());
    }

    /** A word with a normalized box (0..1, top-left). */
    record Word(String text, double left, double top, double width, double height, double confidence) {
    }

    /**
     * @param recognized what the text reading's OCR answered for this page; null when it did not need OCR
     * @param readable   false when that OCR could not read the page (no text, or too poor)
     */
    PageRoute route(PDDocument document, PDFRenderer renderer, int index, OcrPort.OcrPageOutput recognized,
                    boolean readable, double ocrThreshold) {
        try {
            PageRoute route = check(document, renderer, index, recognized, readable, ocrThreshold);
            // Task 0164: one line per page, so a benchmark can be read from the log (no text, no values).
            log.info("PAGE_ROUTED page={} path={} reasons={} ocrConfidence={} signatures={}", route.page(), route.path(),
                    route.reasons(), route.ocrConfidence() == null ? "none"
                            : String.format(Locale.ROOT, "%.3f", route.ocrConfidence()), route.signatures().size());
            return route;
        } catch (IOException | RuntimeException failed) {
            // Never the message: only the page and the type.
            log.warn("PAGE_ROUTING_CHECK_FAILED page={} type={}", index + 1, failed.getClass().getSimpleName());
            return new PageRoute(index + 1, PageRoute.Path.VISION, EnumSet.of(PageRoute.Reason.CHECK_FAILED), null,
                    List.of());
        }
    }

    private PageRoute check(PDDocument document, PDFRenderer renderer, int index, OcrPort.OcrPageOutput recognized,
                            boolean readable, double ocrThreshold) throws IOException {
        PDPage page = document.getPage(index);
        List<Word> layerWords = textLayerWords(document, index);
        int layerChars = layerWords.stream().mapToInt(w -> w.text().length()).sum();
        boolean scanned = imageCoverage(page) >= SCAN_COVERAGE;

        Double ocrConfidence = null;
        double agreement = -1;
        List<Word> ocrWords = List.of();
        int minNative = minNativeChars();
        if (scanned || layerChars < minNative) {
            OcrPort.OcrPageOutput out = recognized != null ? recognized : recognize(renderer, index);
            if (!out.text().isBlank()) ocrConfidence = out.confidence();
            else if (!blank(renderer, index)) ocrConfidence = 0.0;
            ocrWords = words(out);
            if (scanned && layerChars >= minNative) agreement = agreement(layerWords, ocrWords);
        }

        List<double[]> pictures = pictureRegions(renderer.renderImageWithDPI(index, PICTURE_DPI, ImageType.RGB));
        BufferedImage inkImage = renderer.renderImageWithDPI(index, INK_DPI, ImageType.GRAY);
        // On a scan the text layer is not what is visible; only OCR words explain ink there.
        List<Word> explaining = new ArrayList<>(scanned ? List.of() : layerWords);
        for (Word w : ocrWords) {
            if (explains(w)) explaining.add(w);
        }
        List<Word> labels = new ArrayList<>(scanned ? List.of() : layerWords);
        labels.addAll(ocrWords);
        List<double[]> fields = scanned ? List.of() : PdfSignatureFields.on(document, index);
        boolean handwriting = false;
        List<BoundingBox> signatures = new ArrayList<>();
        for (Ink ink : inkRegions(inkImage, explaining, pictures)) {
            double[] region = ink.box();
            if (inSignatureField(region, fields) || nearSignatureLabel(region, labels)) signatures.add(box(region));
            else if (ink.writing()) handwriting = true;
        }
        boolean unreadWord = false;
        for (Word w : ocrWords) {
            if (unread(w) && !inside(w, signatures)) unreadWord = true;
        }

        Set<PageRoute.Reason> reasons = EnumSet.noneOf(PageRoute.Reason.class);
        if (!readable) reasons.add(PageRoute.Reason.NOT_READABLE);
        if (!pictures.isEmpty()) reasons.add(PageRoute.Reason.PICTURE);
        if (agreement >= 0 && agreement < LAYER_AGREEMENT_MIN) reasons.add(PageRoute.Reason.LAYER_DISAGREES);
        if (ocrConfidence != null && ocrConfidence < ocrThreshold || unreadWord) reasons.add(PageRoute.Reason.LOW_OCR_CONFIDENCE);
        if (handwriting) reasons.add(PageRoute.Reason.HANDWRITING);
        PageRoute.Path path = PageRoute.Path.VISION;
        if (reasons.isEmpty()) {
            path = signatures.isEmpty() ? PageRoute.Path.FAST : PageRoute.Path.FAST_SIGNATURE;
            if (!signatures.isEmpty()) reasons.add(PageRoute.Reason.SIGNATURE_ONLY);
        }
        return new PageRoute(index + 1, path, reasons, ocrConfidence, signatures);
    }

    private OcrPort.OcrPageOutput recognize(PDFRenderer renderer, int index) throws IOException {
        BufferedImage image = renderer.renderImageWithDPI(index, Math.max(72, properties.getRenderDpi()), ImageType.RGB);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", png)) throw new IOException("The page image could not be written");
        return ocr.recognize(new OcrPort.OcrPageInput(index + 1, png.toByteArray(), "image/png", image.getWidth(),
                image.getHeight()));
    }

    /** As the text reading decides it. */
    private boolean blank(PDFRenderer renderer, int index) throws IOException {
        BufferedImage image = renderer.renderImageWithDPI(index, Math.max(72, properties.getRenderDpi()), ImageType.RGB);
        return HybridPdfTextExtractionAdapter.darkPixelRatio(image)
                <= Math.max(0.0, properties.getBlankPageDarkPixelRatio());
    }

    private static BoundingBox box(double[] r) {
        double left = Math.max(0, Math.min(1, r[0]));
        double top = Math.max(0, Math.min(1, r[1]));
        double width = Math.min(r[2], 1 - left);
        double height = Math.min(r[3], 1 - top);
        while (left + width > 1.0) width = Math.nextDown(width);
        while (top + height > 1.0) height = Math.nextDown(height);
        return BoundingBox.of(left, top, width, height);
    }

    // --- text layer --------------------------------------------------------------------------------

    static List<Word> textLayerWords(PDDocument document, int index) throws IOException {
        List<Word> words = new ArrayList<>();
        PDPage page = document.getPage(index);
        float pw = page.getMediaBox().getWidth(), ph = page.getMediaBox().getHeight();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> positions) {
                StringBuilder word = new StringBuilder();
                double l = 0, t = 0, r = 0, b = 0;
                for (TextPosition tp : positions) {
                    String u = tp.getUnicode();
                    if (u == null || u.isBlank()) {
                        if (!word.isEmpty()) words.add(new Word(word.toString(), l / pw, t / ph, (r - l) / pw, (b - t) / ph, 1));
                        word.setLength(0);
                        continue;
                    }
                    double x = tp.getXDirAdj(), y = tp.getYDirAdj() - tp.getHeightDir(), x2 = x + tp.getWidthDirAdj(), y2 = tp.getYDirAdj();
                    if (word.isEmpty()) {
                        l = x; t = y; r = x2; b = y2;
                    } else {
                        l = Math.min(l, x); t = Math.min(t, y); r = Math.max(r, x2); b = Math.max(b, y2);
                    }
                    word.append(u);
                }
                if (!word.isEmpty()) words.add(new Word(word.toString(), l / pw, t / ph, (r - l) / pw, (b - t) / ph, 1));
            }
        };
        stripper.setStartPage(index + 1);
        stripper.setEndPage(index + 1);
        stripper.getText(document);
        return words;
    }

    private static List<Word> words(OcrPort.OcrPageOutput out) {
        List<Word> words = new ArrayList<>();
        for (OcrPort.OcrTextSpan span : out.spans()) {
            words.add(new Word(out.text().substring(span.startOffset(), span.endOffset()), span.left(), span.top(),
                    span.width(), span.height(), span.confidence()));
        }
        return words;
    }

    /** How far apart (share of the page) the same word may sit in the text layer and in the OCR. */
    static final double AGREEMENT_DISTANCE = 0.03;

    /**
     * Share of text-layer words (3+ letters or digits) that OCR read as the same word at about the same
     * place on the page. A matching vocabulary in the wrong places does not count.
     */
    static double agreement(List<Word> layer, List<Word> ocr) {
        int total = 0, found = 0;
        for (Word w : layer) {
            String t = token(w.text());
            if (t.length() < 3) continue;
            total++;
            double cx = w.left() + w.width() / 2, cy = w.top() + w.height() / 2;
            for (Word o : ocr) {
                double ox = o.left() + o.width() / 2, oy = o.top() + o.height() / 2;
                if (Math.abs(ox - cx) <= AGREEMENT_DISTANCE && Math.abs(oy - cy) <= AGREEMENT_DISTANCE && token(o.text()).equals(t)) {
                    found++;
                    break;
                }
            }
        }
        return total < 10 ? -1 : (double) found / total;
    }

    private static String token(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    // --- images in the page ------------------------------------------------------------------------

    static double imageCoverage(PDPage page) throws IOException {
        float pageArea = page.getMediaBox().getWidth() * page.getMediaBox().getHeight();
        double[] area = {0};
        PDFStreamEngine engine = new PDFStreamEngine() {
            {
                addOperator(new Concatenate(this));
                addOperator(new SetGraphicsStateParameters(this));
                addOperator(new Save(this));
                addOperator(new Restore(this));
                addOperator(new SetMatrix(this));
                addOperator(new DrawObject(this));
            }

            @Override
            protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
                if ("Do".equals(operator.getName()) && !operands.isEmpty() && operands.get(0) instanceof COSName name) {
                    PDXObject xobject = getResources().getXObject(name);
                    if (xobject instanceof PDImageXObject) {
                        Matrix ctm = getGraphicsState().getCurrentTransformationMatrix();
                        area[0] += Math.abs(ctm.getScalingFactorX() * ctm.getScalingFactorY());
                        return;
                    }
                }
                super.processOperator(operator, operands);
            }
        };
        engine.processPage(page);
        return Math.min(1.0, area[0] / pageArea);
    }

    // --- pictures ----------------------------------------------------------------------------------

    static List<double[]> pictureRegions(BufferedImage image) {
        int cols = image.getWidth() / TILE, rows = image.getHeight() / TILE;
        boolean[][] picture = new boolean[rows][cols];
        for (int ty = 0; ty < rows; ty++) {
            for (int tx = 0; tx < cols; tx++) {
                int nonWhite = 0, mid = 0;
                double saturation = 0;
                for (int y = ty * TILE; y < (ty + 1) * TILE; y++) {
                    for (int x = tx * TILE; x < (tx + 1) * TILE; x++) {
                        int rgb = image.getRGB(x, y);
                        int r = rgb >> 16 & 0xff, g = rgb >> 8 & 0xff, b = rgb & 0xff;
                        int lum = (r * 2126 + g * 7152 + b * 722) / 10000;
                        if (lum < TILE_WHITE) {
                            nonWhite++;
                            int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
                            saturation += max == 0 ? 0 : (max - min) / (double) max;
                        }
                        if (lum >= 60 && lum <= 200) mid++;
                    }
                }
                int n = TILE * TILE;
                double nonWhiteShare = nonWhite / (double) n;
                double meanSat = nonWhite == 0 ? 0 : saturation / nonWhite;
                picture[ty][tx] = nonWhiteShare > TILE_NON_WHITE
                        && (meanSat > TILE_SATURATION || mid / (double) n > TILE_MIDTONE);
            }
        }
        List<double[]> regions = new ArrayList<>();
        for (int[] c : components(picture, 0)) {
            double area = (double) c[4] / (rows * cols);
            if (area >= PICTURE_MIN_AREA) {
                regions.add(new double[]{(double) c[0] / cols, (double) c[1] / rows,
                        (double) (c[2] - c[0] + 1) / cols, (double) (c[3] - c[1] + 1) / rows});
            }
        }
        return regions;
    }

    // --- unexplained ink ---------------------------------------------------------------------------

    /**
     * Task 0164: whether an OCR word explains the ink under it. Any word with a letter or digit does, however unsure
     * OCR was of it: typed text OCR read poorly (fax, noise, skew) is still typed text, not handwriting. Marks OCR
     * read as no word at all, or as bare symbols, stay unexplained.
     */
    static boolean explains(Word word) {
        for (int i = 0; i < word.text().length(); i++) {
            if (Character.isLetterOrDigit(word.text().charAt(i))) return true;
        }
        return false;
    }

    /**
     * Task 0164: a word OCR could not really read: it holds a letter or digit and OCR scored it under
     * {@link #UNREAD_WORD}. It may be a value OCR garbled, so the page goes to the vision model.
     */
    static boolean unread(Word word) {
        return explains(word) && word.confidence() < UNREAD_WORD;
    }

    /** Whether the word's centre lies in one of the boxes (a signature's ink). */
    private static boolean inside(Word word, List<BoundingBox> boxes) {
        double cx = word.left() + word.width() / 2, cy = word.top() + word.height() / 2;
        for (BoundingBox b : boxes) {
            if (cx >= b.left() && cx <= b.left() + b.width() && cy >= b.top() && cy <= b.top() + b.height()) return true;
        }
        return false;
    }

    /** An unexplained-ink region (page shares) and whether it has the shape of writing (task 0164). */
    record Ink(double[] box, boolean writing, int letters, int inkPixels, int letterPixels) {
    }

    static List<Ink> inkRegions(BufferedImage gray, List<Word> explaining, List<double[]> pictures) {
        return inkRegions(inkWithoutLines(gray), explaining, pictures);
    }

    /**
     * The regions of {@code lineFree} (the page's ink with lines taken out, {@link #inkWithoutLines}) that no word or
     * picture explains. {@code lineFree} is left as it was, so one line removal serves every count on the page.
     */
    static List<Ink> inkRegions(boolean[][] lineFree, List<Word> explaining, List<double[]> pictures) {
        int h = lineFree.length, w = h == 0 ? 0 : lineFree[0].length;
        boolean[][] keep = new boolean[h][];
        for (int y = 0; y < h; y++) keep[y] = lineFree[y].clone();
        for (Word word : explaining) clear(keep, word.left(), word.top(), word.width(), word.height(), 2);
        for (double[] p : pictures) clear(keep, p[0], p[1], p[2], p[3], 3);

        int cols = (w + CELL - 1) / CELL, rows = (h + CELL - 1) / CELL;
        int[][] count = new int[rows][cols];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (keep[y][x]) count[y / CELL][x / CELL]++;
        boolean[][] cells = new boolean[rows][cols];
        for (int y = 0; y < rows; y++) for (int x = 0; x < cols; x++) cells[y][x] = count[y][x] >= 3;

        List<Ink> regions = new ArrayList<>();
        for (int[] c : components(cells, JOIN_CELLS)) {
            int inkPixels = 0;
            for (int y = c[1]; y <= c[3]; y++) for (int x = c[0]; x <= c[2]; x++) if (cells[y][x]) inkPixels += count[y][x];
            int pxW = (c[2] - c[0] + 1) * CELL, pxH = (c[3] - c[1] + 1) * CELL;
            if (inkPixels >= REGION_MIN_INK && pxH >= REGION_MIN_HEIGHT && pxW >= REGION_MIN_WIDTH) {
                double[] box = {(double) c[0] * CELL / w, (double) c[1] * CELL / h, (double) pxW / w, (double) pxH / h};
                regions.add(shape(keep, cells, c, box));
            }
        }
        return regions;
    }

    /** The page's ink with long straight lines (form lines, table rules) taken out. */
    static boolean[][] inkWithoutLines(BufferedImage gray) {
        int w = gray.getWidth(), h = gray.getHeight();
        boolean[][] ink = new boolean[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                ink[y][x] = (gray.getRGB(x, y) & 0xff) < INK_LEVEL;
            }
        }
        // long straight lines (form lines, table rules)
        boolean[][] keep = new boolean[h][w];
        for (int y = 0; y < h; y++) System.arraycopy(ink[y], 0, keep[y], 0, w);
        for (int y = 0; y < h; y++) {
            int run = 0;
            for (int x = 0; x <= w; x++) {
                if (x < w && ink[y][x]) run++;
                else {
                    if (run >= LINE_RUN) for (int k = x - run; k < x; k++) keep[y][k] = false;
                    run = 0;
                }
            }
        }
        for (int x = 0; x < w; x++) {
            int run = 0;
            for (int y = 0; y <= h; y++) {
                if (y < h && ink[y][x]) run++;
                else {
                    if (run >= LINE_RUN) for (int k = y - run; k < y; k++) keep[k][x] = false;
                    run = 0;
                }
            }
        }
        return keep;
    }

    /**
     * Task 0164 (owner D7): the region's own ink marks (8-connected pixels of its cells). A letter mark is 5 to 45 px
     * high (at 100 dpi), at most 8 times as wide as high, and a stroke (8 to 70 % of its box inked): specks are too
     * small, scan lines and slanted rules too long and thin, shading and solid blocks too full. Writing: at least two
     * letter marks, or one joined mark 2.5 times as wide as high (a written word), whatever other ink touches them.
     */
    private static Ink shape(boolean[][] keep, boolean[][] cells, int[] c, double[] box) {
        int x0 = c[0] * CELL, y0 = c[1] * CELL;
        int x1 = Math.min(keep[0].length - 1, (c[2] + 1) * CELL - 1), y1 = Math.min(keep.length - 1, (c[3] + 1) * CELL - 1);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        boolean[][] seen = new boolean[bh][bw];
        int[] stack = new int[bw * bh * 2 + 2];
        int ink = 0, letters = 0, letterPixels = 0;
        boolean joinedWord = false;
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) {
                if (seen[y][x] || !inRegion(keep, cells, x0 + x, y0 + y)) continue;
                int minX = x, maxX = x, minY = y, maxY = y, n = 0, sp = 0;
                stack[sp++] = x;
                stack[sp++] = y;
                seen[y][x] = true;
                while (sp > 0) {
                    int cy = stack[--sp], cx = stack[--sp];
                    n++;
                    minX = Math.min(minX, cx); maxX = Math.max(maxX, cx); minY = Math.min(minY, cy); maxY = Math.max(maxY, cy);
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = cx + dx, ny = cy + dy;
                            if (nx < 0 || ny < 0 || nx >= bw || ny >= bh || seen[ny][nx]
                                    || !inRegion(keep, cells, x0 + nx, y0 + ny)) continue;
                            seen[ny][nx] = true;
                            stack[sp++] = nx;
                            stack[sp++] = ny;
                        }
                    }
                }
                ink += n;
                int mw = maxX - minX + 1, mh = maxY - minY + 1;
                double fill = n / (double) (mw * mh);
                if (mh >= LETTER_MIN_HEIGHT && mh <= LETTER_MAX_HEIGHT && mw <= LETTER_MAX_ASPECT * mh
                        && fill >= LETTER_MIN_FILL && fill <= LETTER_MAX_FILL) {
                    letters++;
                    letterPixels += n;
                    if (mw >= JOINED_WORD_ASPECT * mh) joinedWord = true;
                }
            }
        }
        boolean writing = letters >= 2 || joinedWord;
        return new Ink(box, writing, letters, ink, letterPixels);
    }

    /** Unexplained ink in a cell that counted for the region. */
    private static boolean inRegion(boolean[][] keep, boolean[][] cells, int x, int y) {
        return keep[y][x] && cells[y / CELL][x / CELL];
    }

    private static void clear(boolean[][] mask, double l, double t, double bw, double bh, int pad) {
        int h = mask.length, w = mask[0].length;
        int x0 = Math.max(0, (int) Math.floor(l * w) - pad), y0 = Math.max(0, (int) Math.floor(t * h) - pad);
        int x1 = Math.min(w - 1, (int) Math.ceil((l + bw) * w) + pad), y1 = Math.min(h - 1, (int) Math.ceil((t + bh) * h) + pad);
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) mask[y][x] = false;
    }

    /** Task 0164: the word itself is a signature label ("Signature:", "Initials", "Sign", "DocuSigned"). */
    static boolean signatureWord(String text) {
        return SIGN_WORDS.contains(token(text));
    }

    static boolean nearSignatureLabel(double[] region, List<Word> labels) {
        double rl = region[0], rt = region[1], rr = region[0] + region[2], rb = region[1] + region[3];
        for (Word word : labels) {
            if (!signatureWord(word.text())) continue;
            double wcY = word.top() + word.height() / 2;
            double wr = word.left() + word.width();
            boolean sameRowLeft = wcY >= rt - region[3] && wcY <= rb + region[3] * 0.5
                    && wr <= rl + 0.02 && rl - wr < 0.35;
            boolean below = word.top() >= rb - 0.005 && word.top() - rb < 0.035
                    && word.left() < rr && wr > rl - 0.05;
            double wb = word.top() + word.height();
            boolean docuSignedAbove = SIGNED_ABOVE.equals(token(word.text())) && wb <= rt + 0.005 && rt - wb < 0.035
                    && word.left() < rr && wr > rl - 0.05;
            if (sameRowLeft || below || docuSignedAbove) return true;
        }
        return false;
    }

    /** Task 0164: most of the region lies inside one of the PDF's own signature fields (page shares). */
    static boolean inSignatureField(double[] region, List<double[]> fields) {
        for (double[] f : fields) {
            double w = Math.min(region[0] + region[2], f[0] + f[2]) - Math.max(region[0], f[0]);
            double h = Math.min(region[1] + region[3], f[1] + f[3]) - Math.max(region[1], f[1]);
            if (w > 0 && h > 0 && w * h >= 0.5 * region[2] * region[3]) return true;
        }
        return false;
    }

    /**
     * Connected components of true cells, joining cells up to {@code join} apart.
     * Each result is {minX, minY, maxX, maxY, cellCount}.
     */
    static List<int[]> components(boolean[][] grid, int join) {
        int rows = grid.length, cols = rows == 0 ? 0 : grid[0].length;
        boolean[][] seen = new boolean[rows][cols];
        List<int[]> out = new ArrayList<>();
        int[] stack = new int[rows * cols * 2 + 2];
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                if (!grid[y][x] || seen[y][x]) continue;
                int minX = x, minY = y, maxX = x, maxY = y, n = 0, sp = 0;
                stack[sp++] = x;
                stack[sp++] = y;
                seen[y][x] = true;
                while (sp > 0) {
                    int cy = stack[--sp], cx = stack[--sp];
                    n++;
                    minX = Math.min(minX, cx); maxX = Math.max(maxX, cx); minY = Math.min(minY, cy); maxY = Math.max(maxY, cy);
                    for (int dy = -join - 1; dy <= join + 1; dy++) {
                        for (int dx = -join - 1; dx <= join + 1; dx++) {
                            if (join == 0 && Math.abs(dx) + Math.abs(dy) != 1) continue;
                            int nx = cx + dx, ny = cy + dy;
                            if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || seen[ny][nx] || !grid[ny][nx]) continue;
                            seen[ny][nx] = true;
                            stack[sp++] = nx;
                            stack[sp++] = ny;
                        }
                    }
                }
                out.add(new int[]{minX, minY, maxX, maxY, n});
            }
        }
        return out;
    }
}
