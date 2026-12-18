package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.util.Matrix;
import org.springframework.beans.factory.annotation.Autowired;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import com.securedoc.platform.infrastructure.pdf.TempFileCleanup;
import com.securedoc.platform.infrastructure.pdf.TempFileReplayableContent;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import javax.imageio.ImageIO;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * PDFBox V1 permanent-redaction adapter.
 *
 * <p>Despite the name, the implementation is selective rather than flattening the entire document:
 * <ul>
 *   <li>Pages that contain redaction targets are rendered and burn-flattened.</li>
 *   <li>Untouched pages are imported losslessly so their native text/vector content,
 *       searchability, and compact representation are preserved. Task 0050: their annotations and form
 *       fields become part of the page as they look, and nothing hidden is copied ({@link PdfOutputCleaner}).
 *       A page that can show a hidden layer is drawn as an image instead.</li>
 *   <li>A new document is always created, so source document metadata, attachments and earlier
 *       saves are not copied.</li>
 *   <li>Original text is never preserved on a page that contains a redaction target.</li>
 *   <li>Task 0044 (option B, searchable on): a page with redaction targets also gets an invisible text layer made by
 *       OCR of its already-redacted image, so the page is searchable and a covered value cannot reach the text.
 *       Off is exactly the output above.</li>
 *   <li>Task 0057: under a licence for tests only, every page carries a mark ({@link NonProductionMark}). Without it the
 *       output is exactly the output above.</li>
 * </ul>
 *
 * <p>This keeps irreversible redaction semantics while avoiding the large file-size and
 * searchability penalty of rasterizing every page in a mostly-unredacted document.
 *
 * <p>PDFBox types are not exposed outside this class. Document text/content is not logged.
 */
@Component
public class PdfBoxBurnFlatRedactionAdapter implements PdfRedactionPort {

    /** Render redacted/dynamic pages at 150 DPI for current V1 visual quality. */
    static final float RENDER_DPI = 150f;
    /**
     * Task 0044: the redacted page image is enlarged this much (no new detail, only the same pixels interpolated)
     * before OCR, because Tesseract reads 150 DPI text poorly. The page itself stays the 150 DPI image.
     */
    static final int OCR_UPSCALE = 2;

    /** The dates of the output (task 0050). Fixed by tests that compare two outputs byte for byte. */
    java.time.Clock clock = java.time.Clock.systemUTC();

    /** The smallest cover drawn, in pixels of the page image (about 2 mm at {@link #RENDER_DPI}). */
    static final int SMALLEST_COVER_PIXELS = 12;

    /** Null when built without OCR (tests of today's output); a searchable request then refuses. */
    private final OcrPort ocr;

    /** Today's engine without OCR: image-only redacted pages. */
    public PdfBoxBurnFlatRedactionAdapter() {
        this.ocr = null;
    }

    @Autowired
    public PdfBoxBurnFlatRedactionAdapter(OcrPort ocr) {
        this.ocr = Objects.requireNonNull(ocr);
    }

    /** W10 (3b): {@code securedoc.redaction.burn-turned-words.enabled}, default off. */
    private boolean burnTurnedWords;

    /**
     * W10 (3b, design chat 14 Dec 12:28 (b)): the hidden text writes a turned OCR word turned ({@link #turnedWords}), so
     * the finished page's text matches its picture and the turned-text reading (tasks 0300, 0324) works on scans too.
     */
    @Autowired
    public void burnTurnedWords(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.BURN_TURNED_WORDS_VALUE)
            boolean on) {
        this.burnTurnedWords = on;
    }

    /**
     * W10 (3b, C's look 15:46, change 2): turned words are written turned only while the turned-text reading (task 0300)
     * is on; with it off the extraction reads rotated glyphs a character or two a line, worse than upright words.
     */
    private boolean turnedText = true;
    private final java.util.concurrent.atomic.AtomicBoolean refusedLogged = new java.util.concurrent.atomic.AtomicBoolean();

    @Autowired
    public void turnedText(
            @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.TURNED_TEXT_VALUE)
            boolean on) {
        this.turnedText = on;
    }

    /** The burn writes turned words turned: its own switch on and the turned-text reading on. */
    boolean writesTurned() {
        if (burnTurnedWords && !turnedText && refusedLogged.compareAndSet(false, true)) {
            org.slf4j.LoggerFactory.getLogger(PdfBoxBurnFlatRedactionAdapter.class)
                    .warn("BURN_TURNED_WORDS_REFUSED reason=turned-text-off");
        }
        return burnTurnedWords && turnedText;
    }

    @Override
    public RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets) {
        return redact(originalPdf, targets, RedactionOptions.IMAGE_ONLY);
    }

    @Override
    public RedactionOutput redact(InputStream originalPdf, List<RedactionTarget> targets, RedactionOptions options) {
        boolean searchable = options != null && options.searchableText();
        boolean mark = options != null && options.nonProductionMark();
        if (searchable && ocr == null) {
            // Fail closed: never return image-only pages when a text layer was asked for.
            throw new RedactionEngineException("Searchable redacted pages need OCR, which is not available",
                    new IOException("OCR not available"));
        }
        List<RedactionTarget> safeTargets = targets == null ? List.of() : List.copyOf(targets);
        Map<Integer, List<RedactionTarget>> targetsByPage = safeTargets.stream()
                .collect(Collectors.groupingBy(RedactionTarget::pageNumber));
        Path outputPath = null;
        TempFileReplayableContent content = null;

        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(originalPdf, "lexavault-redaction-source-");
             PDDocument outputDoc = PdfBoxTempFileSupport.newDiskBackedDocument()) {
            PDDocument sourceDoc = staged.document();
            int pageCount = sourceDoc.getNumberOfPages();
            PDFRenderer renderer = new PDFRenderer(sourceDoc);
            // Task 0111 (R6): the same annotations as on a copied page; a comment note's icon is not drawn.
            renderer.setAnnotationsFilter(PdfOutputCleaner::drawnIntoThePage);
            int totalRedactions = 0;
            int copiesCovered = 0;
            java.util.Set<String> coveredValues = StillReadable.coveredValues(safeTargets);

            for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
                int pageNumber = pageIndex + 1;
                PDPage sourcePage = sourceDoc.getPage(pageIndex);
                List<RedactionTarget> pageTargets = targetsByPage.getOrDefault(pageNumber, List.of());

                if (!pageTargets.isEmpty() || mustBeDrawn(sourceDoc, sourcePage)) {
                    BufferedImage pageImage = renderer.renderImageWithDPI(pageIndex, RENDER_DPI);
                    try {
                        OcrPort.OcrPageOutput reading = null;
                        if (!pageTargets.isEmpty()) {
                            applyRedactionBoxes(pageImage, pageTargets);
                            totalRedactions += pageTargets.size();
                            StillCovered still = coverWhatIsStillReadable(pageNumber, pageImage, coveredValues);
                            copiesCovered += still.covers();
                            reading = still.reading();
                        }
                        PDPage outputPage = addImagePage(outputDoc, pageImage);
                        if (searchable) {
                            // Option B: OCR of the already-redacted image, so a covered value cannot reach the text.
                            addInvisibleText(outputDoc, outputPage,
                                    reading != null ? reading : recognize(pageNumber, pageImage));
                        }
                        if (mark) NonProductionMark.draw(outputDoc, outputPage, pageTargets);
                    } finally {
                        pageImage.flush();
                    }
                } else {
                    PdfOutputCleaner.copyPage(sourceDoc, outputDoc, sourcePage);
                    if (mark) NonProductionMark.draw(outputDoc, outputDoc.getPage(pageIndex), List.of());
                }
            }

            boolean signed = !sourceDoc.getSignatureDictionaries().isEmpty();
            PdfOutputCleaner.clean(outputDoc, clock.instant());
            if (mark) NonProductionMark.flag(outputDoc);
            outputPath = PdfBoxTempFileSupport.newOutputPath("lexavault-redaction-output-");
            PdfBoxTempFileSupport.saveInto(outputDoc, outputPath);
            content = TempFileReplayableContent.owned(outputPath);
            outputPath = null;
            return new RedactionOutput(content, pageCount, totalRedactions, signed, copiesCovered);
        } catch (IOException e) {
            // Task 0023 B9 (#373): also reached when closing the staged source fails after the
            // output was created; the caller never receives it, so remove it here.
            if (content != null) content.close();
            throw new RedactionEngineException("Failed to perform PDF redaction", e);
        } catch (RuntimeException e) {
            if (content != null) content.close();
            throw e;
        } finally {
            // Task 0023 B9 (#373): the redacted temp output is removed on every failure path.
            // A failed delete is logged with a temp id, never a name or path.
            if (outputPath != null) {
                TempFileCleanup.deleteQuietly(outputPath, "REDACTION_OUTPUT");
            }
        }
    }

    /**
     * Another copy of a covered value printed elsewhere on the page (a card's machine-readable line, a margin note) is
     * covered too: the redacted image is read, and each copy still readable gets its cover ({@link StillReadable}).
     * Returns the reading of the image as it is now (null when nothing could be read or nothing was asked), so the text
     * layer is made from the finished image, and how many covers it drew, so the copy's count of covers is what it carries.
     * The check of the finished copy still runs after, unchanged.
     */
    private StillCovered coverWhatIsStillReadable(int pageNumber, BufferedImage pageImage,
                                                  java.util.Set<String> coveredValues) throws IOException {
        if (ocr == null || coveredValues.isEmpty()) return new StillCovered(null, 0);
        OcrPort.OcrPageOutput reading = recognize(pageNumber, pageImage);
        List<RedactionTarget> copies = StillReadable.covers(pageNumber, reading, coveredValues);
        if (copies.isEmpty()) return new StillCovered(reading, 0);
        applyRedactionBoxes(pageImage, copies);
        org.slf4j.LoggerFactory.getLogger(PdfBoxBurnFlatRedactionAdapter.class)
                .info("STILL_READABLE_COVERED page={} covers={}", pageNumber, copies.size());
        return new StillCovered(recognize(pageNumber, pageImage), copies.size());
    }

    /** The page's reading after the extra covers, and how many were drawn. */
    private record StillCovered(OcrPort.OcrPageOutput reading, int covers) {
    }

    /** A page that could show a hidden layer, or whose content cannot be read, is never copied. */
    private static boolean mustBeDrawn(PDDocument source, PDPage page) {
        try {
            if (PdfOutputCleaner.hasHiddenLayer(source, page)) return true;
            PageContent.tokens(page);
            return false;
        } catch (IOException | RuntimeException unreadable) {
            return true;
        }
    }

    /** Draws solid black rectangles on the rendered page image at normalized coordinates. */
    private void applyRedactionBoxes(BufferedImage image, List<RedactionTarget> targets) {
        int imgWidth = image.getWidth();
        int imgHeight = image.getHeight();

        Graphics2D g2d = image.createGraphics();
        try {
            g2d.setColor(Color.BLACK);

            for (RedactionTarget target : targets) {
                if (target.isTurned()) {
                    // T37: a turned cover is filled as its own shape (a rectangle along the slope), not its upright box.
                    PdfRedactionPort.Quad q = target.turned();
                    double[] qx = q.xs(), qy = q.ys();
                    java.awt.geom.Path2D.Double shape = new java.awt.geom.Path2D.Double();
                    shape.moveTo(qx[0] * imgWidth, qy[0] * imgHeight);
                    for (int i = 1; i < 4; i++) shape.lineTo(qx[i] * imgWidth, qy[i] * imgHeight);
                    shape.closePath();
                    g2d.fill(shape);
                    // Its edge pixels too: no part of a digit is left half-covered by anti-aliasing.
                    g2d.setStroke(new java.awt.BasicStroke(1.5f));
                    g2d.draw(shape);
                    continue;
                }
                // Outward, never rounded inward: the cover holds every pixel of its target. A cover of a few pixels is
                // grown to the smallest one that still reads as covered at a lower resolution (the check's).
                int x = (int) Math.floor(target.left() * imgWidth);
                int y = (int) Math.floor(target.top() * imgHeight);
                int w = (int) Math.ceil((target.left() + target.width()) * imgWidth) - x;
                int h = (int) Math.ceil((target.top() + target.height()) * imgHeight) - y;
                if (w < SMALLEST_COVER_PIXELS) {
                    x -= (SMALLEST_COVER_PIXELS - w) / 2;
                    w = SMALLEST_COVER_PIXELS;
                }
                if (h < SMALLEST_COVER_PIXELS) {
                    y -= (SMALLEST_COVER_PIXELS - h) / 2;
                    h = SMALLEST_COVER_PIXELS;
                }

                x = Math.max(0, Math.min(x, imgWidth - 1));
                y = Math.max(0, Math.min(y, imgHeight - 1));
                w = Math.min(w, imgWidth - x);
                h = Math.min(h, imgHeight - y);

                g2d.fillRect(x, y, w, h);
            }
            // Task 0062: after every cover is drawn, so nothing of the original is under the digits.
            for (RedactionTarget target : targets) {
                if (target.kept() != null) drawKeptDigits(g2d, target, imgWidth, imgHeight);
            }
        } finally {
            g2d.dispose();
        }
    }

    private static final String[] DIGIT_GLYPHS = {"zero", "one", "two", "three", "four", "five", "six", "seven",
            "eight", "nine"};
    /** Smaller digits are not readable at the page's resolution; the cover then stays plain. */
    private static final double SMALLEST_DIGIT_PIXELS = 7;

    /** Draws the kept digits in white on the end of the cover. The shapes come from PDFBox's own font. */
    private static void drawKeptDigits(Graphics2D g2d, RedactionTarget target, int imgWidth, int imgHeight) {
        RedactionTarget area = target.keptPart();
        double areaWidth = area.width() * imgWidth;
        double areaHeight = area.height() * imgHeight;
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        try {
            float[] em = font.getFontMatrix().getScaleX() == 0 ? null
                    : new float[]{font.getFontMatrix().getScaleX(), font.getFontMatrix().getScaleY()};
            if (em == null) return;
            String digits = target.kept().digitsToDraw();
            double capHeight = 0.0;
            double width = 0.0; // of one em
            for (char c : digits.toCharArray()) {
                capHeight = Math.max(capHeight, font.getPath(DIGIT_GLYPHS[c - '0']).getBounds2D().getMaxY() * em[1]);
                width += font.getStringWidth(String.valueOf(c)) / 1000.0;
            }
            if (capHeight <= 0 || width <= 0) return;
            double size = Math.min(areaHeight * 0.70 / capHeight, areaWidth * 0.92 / width);
            if (size * capHeight < SMALLEST_DIGIT_PIXELS) return;
            double x = area.left() * imgWidth + (areaWidth - size * width) / 2;
            double baseline = area.top() * imgHeight + (areaHeight + size * capHeight) / 2;
            Object before = g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.setColor(Color.WHITE);
            for (char c : digits.toCharArray()) {
                java.awt.geom.AffineTransform place = java.awt.geom.AffineTransform.getTranslateInstance(x, baseline);
                place.scale(size * em[0], -size * em[1]);
                g2d.fill(place.createTransformedShape(font.getPath(DIGIT_GLYPHS[c - '0'])));
                x += size * font.getStringWidth(String.valueOf(c)) / 1000.0;
            }
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, before);
            g2d.setColor(Color.BLACK);
        } catch (IOException e) {
            // The cover stays plain: the value is removed in full.
        }
    }

    /** Adds a rendered page image as a new PDF page. */
    private PDPage addImagePage(PDDocument doc, BufferedImage image) throws IOException {
        float pageWidth = image.getWidth() * 72f / RENDER_DPI;
        float pageHeight = image.getHeight() * 72f / RENDER_DPI;

        PDPage page = new PDPage(new PDRectangle(pageWidth, pageHeight));
        doc.addPage(page);

        PDImageXObject pdImage = LosslessFactory.createFromImage(doc, image);
        try (PDPageContentStream contentStream = new PDPageContentStream(doc, page)) {
            contentStream.drawImage(pdImage, 0, 0, pageWidth, pageHeight);
        }
        return page;
    }

    /** OCR of the redacted page image (enlarged, see {@link #OCR_UPSCALE}). The text stays in memory only. */
    private OcrPort.OcrPageOutput recognize(int pageNumber, BufferedImage redactedImage) throws IOException {
        int w = redactedImage.getWidth() * OCR_UPSCALE;
        int h = redactedImage.getHeight() * OCR_UPSCALE;
        BufferedImage enlarged = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = enlarged.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(redactedImage, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        try (ByteArrayOutputStream png = new ByteArrayOutputStream()) {
            ImageIO.write(enlarged, "png", png);
            OcrPort.OcrPageInput input = new OcrPort.OcrPageInput(pageNumber, png.toByteArray(), "image/png", w, h);
            // Task 0218: the burn's reading is always the standard one, whatever the platform's reading.
            return com.securedoc.platform.application.reading.ReadingScope.standard(() -> ocr.recognize(input));
        } finally {
            enlarged.flush();
        }
    }

    /**
     * Adds the OCR words as invisible text (rendering mode "neither") over their place on the image: the standard
     * "image plus hidden text" page, so the page can be searched and copied. Each word is sized to its OCR box.
     * Characters the standard font cannot encode are left out; a word with none left is skipped.
     */
    void addInvisibleText(PDDocument doc, PDPage page, OcrPort.OcrPageOutput ocrOutput) throws IOException {
        if (ocrOutput.spans().isEmpty()) return;
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        float pageWidth = page.getMediaBox().getWidth();
        float pageHeight = page.getMediaBox().getHeight();
        String text = ocrOutput.text();
        java.util.Map<OcrPort.OcrTextSpan, Boolean> turned = writesTurned()
                ? turnedWords(ocrOutput, pageWidth, pageHeight) : java.util.Map.of();
        try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
            cs.beginText();
            cs.setRenderingMode(RenderingMode.NEITHER);
            for (OcrPort.OcrTextSpan span : ocrOutput.spans()) {
                if (span.endOffset() > text.length() || span.endOffset() <= span.startOffset()) continue;
                Boolean up = turned.get(span);
                if (up != null) {
                    writeTurned(cs, font, encodable(font, text.substring(span.startOffset(), span.endOffset()).strip()),
                            span, pageWidth, pageHeight, up);
                    continue;
                }
                String word = encodable(font, text.substring(span.startOffset(), span.endOffset()).strip());
                if (word.isEmpty()) continue;
                float boxWidth = (float) (span.width() * pageWidth);
                float boxHeight = (float) (span.height() * pageHeight);
                if (boxWidth <= 0 || boxHeight <= 0) continue;
                float fontSize = Math.max(1f, boxHeight);
                float natural = font.getStringWidth(word) / 1000f * fontSize;
                if (natural <= 0) continue;
                float x = (float) (span.left() * pageWidth);
                // Baseline a fifth of the box above its bottom, room for descenders.
                float y = (float) (pageHeight - (span.top() + span.height()) * pageHeight) + boxHeight * 0.2f;
                cs.setFont(font, fontSize);
                cs.setHorizontalScaling(100f * boxWidth / natural);
                cs.setTextMatrix(Matrix.getTranslateInstance(x, y));
                cs.showText(word);
            }
            cs.endText();
        }
    }

    /** W10 (3b): a turned word has at least this many letters or digits. */
    static final int TURNED_MIN_CHARACTERS = 3;
    /**
     * W10 (3b): and a box at least this much taller than wide. Replay of the 14 Dec burns: words of a turned note stand at
     * 1.6 and more, upright OCR noise of three characters ("9.9", "pr,") at about 1.0.
     */
    static final double TURNED_RATIO = 1.5;

    /**
     * W10 (3b): the OCR words printed turned, each with its direction (true: reading up the page, false: down). Words of
     * {@link #TURNED_MIN_CHARACTERS} or more letters or digits whose boxes are {@link #TURNED_RATIO} times taller than wide,
     * two at least stacked in one column, are turned. A shorter word stacked in
     * one column with a turned word (across its width at least half of the narrower, no more than one column width above
     * or below), whose box is no wider than tall, is turned with it (NV's two-character word under the turned note). A
     * column's direction is the OCR's reading order down it: words read top to bottom are turned down the page, words read
     * bottom to top (and a lone word) up it. In memory only.
     */
    static java.util.Map<OcrPort.OcrTextSpan, Boolean> turnedWords(OcrPort.OcrPageOutput ocrOutput, double pageWidth,
                                                                   double pageHeight) {
        String text = ocrOutput.text();
        List<OcrPort.OcrTextSpan> spans = new ArrayList<>();
        for (OcrPort.OcrTextSpan s : ocrOutput.spans()) {
            if (s.endOffset() <= text.length() && s.endOffset() > s.startOffset()) spans.add(s);
        }
        java.util.Set<OcrPort.OcrTextSpan> tall = new java.util.LinkedHashSet<>();
        for (OcrPort.OcrTextSpan s : spans) {
            String w = text.substring(s.startOffset(), s.endOffset()).replaceAll("[^\\p{L}\\p{N}]", "");
            if (w.length() >= TURNED_MIN_CHARACTERS && s.height() * pageHeight >= TURNED_RATIO * s.width() * pageWidth) {
                tall.add(s);
            }
        }
        // A turned line: two such words at least, stacked in one column. A lone tall word ("iss" on a licence, OCR noise)
        // stays upright, as before.
        java.util.Set<OcrPort.OcrTextSpan> turned = new java.util.LinkedHashSet<>();
        for (OcrPort.OcrTextSpan s : tall) {
            for (OcrPort.OcrTextSpan t : tall) {
                if (t != s && near(s, t, pageWidth, pageHeight, SEED_GAP_WIDTHS)) {
                    turned.add(s);
                    break;
                }
            }
        }
        if (turned.isEmpty()) return java.util.Map.of();
        boolean grew = true;
        while (grew) {
            grew = false;
            for (OcrPort.OcrTextSpan s : spans) {
                if (turned.contains(s)) continue;
                String w = text.substring(s.startOffset(), s.endOffset()).strip();
                if (w.length() >= TURNED_MIN_CHARACTERS || s.width() * pageWidth > s.height() * pageHeight) continue;
                for (OcrPort.OcrTextSpan t : List.copyOf(turned)) {
                    if (stacked(s, t, pageWidth, pageHeight)) {
                        turned.add(s);
                        grew = true;
                        break;
                    }
                }
            }
        }
        // C's look 15:46, change 1: one direction per turned column, never per word. The turned words fall into connected
        // columns (near one another, short words between); each column's direction is decided once from the OCR's order
        // down it (read top to bottom: turned down the page; bottom to top, or a lone word: up), so every word of one
        // column is written at one angle and reads back as one line.
        java.util.Map<OcrPort.OcrTextSpan, Boolean> out = new java.util.HashMap<>();
        List<OcrPort.OcrTextSpan> left = new ArrayList<>(turned);
        while (!left.isEmpty()) {
            List<OcrPort.OcrTextSpan> column = new ArrayList<>(List.of(left.remove(0)));
            for (int i = 0; i < column.size(); i++) {
                OcrPort.OcrTextSpan s = column.get(i);
                for (java.util.Iterator<OcrPort.OcrTextSpan> it = left.iterator(); it.hasNext(); ) {
                    OcrPort.OcrTextSpan t = it.next();
                    if (near(s, t, pageWidth, pageHeight, SEED_GAP_WIDTHS)) {
                        column.add(t);
                        it.remove();
                    }
                }
            }
            column.sort(java.util.Comparator.comparingInt(OcrPort.OcrTextSpan::startOffset));
            OcrPort.OcrTextSpan first = column.get(0);
            OcrPort.OcrTextSpan last = column.get(column.size() - 1);
            boolean up = column.size() < 2 || last.top() < first.top();
            for (OcrPort.OcrTextSpan s : column) out.put(s, up);
        }
        return out;
    }

    private static boolean sameColumn(OcrPort.OcrTextSpan a, OcrPort.OcrTextSpan b) {
        double across = Math.min(a.left() + a.width(), b.left() + b.width()) - Math.max(a.left(), b.left());
        return across >= 0.5 * Math.min(a.width(), b.width());
    }

    /** W10 (3b): two tall words this many column widths apart, or nearer, make a turned line (short words between). */
    static final double SEED_GAP_WIDTHS = 3;

    private static boolean stacked(OcrPort.OcrTextSpan a, OcrPort.OcrTextSpan b, double pageWidth, double pageHeight) {
        return near(a, b, pageWidth, pageHeight, 1);
    }

    private static boolean near(OcrPort.OcrTextSpan a, OcrPort.OcrTextSpan b, double pageWidth, double pageHeight,
                                double widths) {
        if (!sameColumn(a, b)) return false;
        double gap = Math.max(a.top(), b.top()) - Math.min(a.top() + a.height(), b.top() + b.height());
        return gap * pageHeight <= widths * Math.max(a.width(), b.width()) * pageWidth;
    }

    /** W10 (3b): one word printed turned in its box: its glyphs run along the box's height, sized to its width. */
    private static void writeTurned(PDPageContentStream cs, PDType1Font font, String word, OcrPort.OcrTextSpan span,
                                    float pageWidth, float pageHeight, boolean up) throws IOException {
        if (word.isEmpty()) return;
        float boxWidth = (float) (span.width() * pageWidth);
        float boxHeight = (float) (span.height() * pageHeight);
        if (boxWidth <= 0 || boxHeight <= 0) return;
        float fontSize = Math.max(1f, boxWidth);
        float natural = font.getStringWidth(word) / 1000f * fontSize;
        if (natural <= 0) return;
        float left = (float) (span.left() * pageWidth);
        float bottom = (float) (pageHeight - (span.top() + span.height()) * pageHeight);
        cs.setFont(font, fontSize);
        cs.setHorizontalScaling(100f * boxHeight / natural);
        // Reading up: the baseline near the box's right edge (the glyphs' tops point left), from its bottom; down: near
        // its left edge, from its top. A fifth of the box is left for descenders, as for upright words.
        cs.setTextMatrix(up ? Matrix.getRotateInstance(Math.PI / 2, left + boxWidth * 0.8f, bottom)
                : Matrix.getRotateInstance(-Math.PI / 2, left + boxWidth * 0.2f, bottom + boxHeight));
        cs.showText(word);
    }

    private static String encodable(PDType1Font font, String word) {
        StringBuilder out = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            String c = String.valueOf(word.charAt(i));
            try {
                font.encode(c);
                out.append(c);
            } catch (IllegalArgumentException | IOException e) {
                // Not in the font's encoding: left out of the hidden text.
            }
        }
        return out.toString();
    }
}
