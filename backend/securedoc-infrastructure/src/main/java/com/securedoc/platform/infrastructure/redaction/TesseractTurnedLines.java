package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.TurnedLinesPort;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import com.securedoc.platform.infrastructure.ocr.TesseractPipe;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Task 0328 (R1/R3; design chat 10 Dec 09:40; proof of concept {@code queue/docs/turned-poc/result-t1.md}): the turned
 * lines of a PDF's pages, read the way the final check reads a burned page. The page is rendered as the burn renders it
 * ({@link PdfBoxBurnFlatRedactionAdapter#RENDER_DPI}, the same annotations), enlarged as the burn enlarges it before OCR
 * ({@link PdfBoxBurnFlatRedactionAdapter#OCR_UPSCALE}, bicubic), and read by Tesseract with the OCR settings
 * ({@link TesseractOcrProperties}: executable, language, page mode, time limit) as TSV, which keeps Tesseract's own
 * lines. A line is turned when its box is at least {@link #TURNED_RATIO} times taller than wide.
 *
 * <p>Words stay in memory; the image and the TSV pass through Tesseract's input and output ({@link TesseractPipe}),
 * never a file. A page that cannot be read is left out (its failure's type is logged, nothing about the page). Never
 * throws.
 */
public class TesseractTurnedLines implements TurnedLinesPort {

    private static final Logger log = LoggerFactory.getLogger(TesseractTurnedLines.class);

    /** Fixed by the proof of concept, never tuned. */
    static final double TURNED_RATIO = 2.5;

    private final TesseractOcrProperties properties;

    public TesseractTurnedLines(TesseractOcrProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public Map<Integer, List<List<Word>>> turnedLines(InputStream pdf, Set<Integer> pages) {
        Map<Integer, List<List<Word>>> out = new TreeMap<>();
        if (pdf == null || pages == null || pages.isEmpty()) return out;
        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(pdf, "lexavault-turned-lines-")) {
            PDFRenderer renderer = new PDFRenderer(staged.document());
            renderer.setAnnotationsFilter(PdfOutputCleaner::drawnIntoThePage);
            int count = staged.document().getNumberOfPages();
            for (int page : new java.util.TreeSet<>(pages)) {
                if (page < 1 || page > count) continue;
                try {
                    List<List<Word>> lines = read(renderer, page);
                    if (!lines.isEmpty()) out.put(page, lines);
                } catch (Exception e) {
                    if (Thread.currentThread().isInterrupted()) break;
                    log.warn("TURNED_LINES_PAGE_NOT_READ page={} type={}", page, e.getClass().getSimpleName());
                }
            }
        } catch (Exception e) {
            log.warn("TURNED_LINES_NOT_READ pages={} type={}", pages.size(), e.getClass().getSimpleName());
        }
        return out;
    }

    /**
     * Task 0358: the turned lines of one page (1-based) of a document already open, read as {@link #turnedLines} reads
     * them; empty when the page has none or cannot be read. Never throws.
     */
    public List<List<Word>> turnedLines(org.apache.pdfbox.pdmodel.PDDocument document, int page) {
        if (document == null || page < 1 || page > document.getNumberOfPages()) return List.of();
        try {
            PDFRenderer renderer = new PDFRenderer(document);
            renderer.setAnnotationsFilter(PdfOutputCleaner::drawnIntoThePage);
            return read(renderer, page);
        } catch (Exception e) {
            log.warn("TURNED_LINES_PAGE_NOT_READ page={} type={}", page, e.getClass().getSimpleName());
            return List.of();
        }
    }

    /** The page's turned lines; the image goes to Tesseract on its input and the TSV comes back on its output. */
    private List<List<Word>> read(PDFRenderer renderer, int page) throws Exception {
        BufferedImage image = renderer.renderImageWithDPI(page - 1, PdfBoxBurnFlatRedactionAdapter.RENDER_DPI);
        int w = image.getWidth() * PdfBoxBurnFlatRedactionAdapter.OCR_UPSCALE;
        int h = image.getHeight() * PdfBoxBurnFlatRedactionAdapter.OCR_UPSCALE;
        BufferedImage enlarged = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = enlarged.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image, 0, 0, w, h, null);
        } finally {
            g.dispose();
            image.flush();
        }
        byte[] png;
        try (java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream()) {
            ImageIO.write(enlarged, "png", bytes);
            png = bytes.toByteArray();
        } finally {
            enlarged.flush();
        }
        TesseractPipe.Answer answer = TesseractPipe.run(properties.getExecutable(), List.of("-l", properties.getLanguage(),
                "--psm", Integer.toString(properties.getPageSegmentationMode()), "tsv"), png,
                properties.getTimeoutSeconds(), 64 * 1024 * 1024);
        if (answer.timedOut()) throw new java.util.concurrent.TimeoutException("tesseract");
        if (answer.exitStatus() != 0) throw new IllegalStateException("tesseract exit " + answer.exitStatus());
        if (answer.cut()) throw new IllegalStateException("tesseract answer not read whole");
        return turned(answer.lines(), w, h);
    }

    /**
     * The turned lines of a Tesseract TSV reading of a {@code width} x {@code height} image: words (level 5) grouped by
     * block, paragraph and line, in Tesseract's order; a line whose box is at least {@link #TURNED_RATIO} times taller
     * than wide is turned. Boxes as fractions of the image.
     */
    static List<List<Word>> turned(List<String> tsv, int width, int height) {
        Map<String, List<int[]>> boxes = new LinkedHashMap<>();
        Map<String, List<String>> texts = new LinkedHashMap<>();
        for (String row : tsv) {
            String[] c = row.split("\t", -1);
            if (c.length < 12 || !"5".equals(c[0]) || c[11].isBlank()) continue;
            int[] b;
            try {
                b = new int[]{Integer.parseInt(c[6]), Integer.parseInt(c[7]), Integer.parseInt(c[8]), Integer.parseInt(c[9])};
            } catch (NumberFormatException e) {
                continue;
            }
            if (b[2] <= 0 || b[3] <= 0) continue;
            String key = c[1] + "/" + c[2] + "/" + c[3] + "/" + c[4];
            boxes.computeIfAbsent(key, k -> new ArrayList<>()).add(b);
            texts.computeIfAbsent(key, k -> new ArrayList<>()).add(c[11]);
        }
        List<List<Word>> out = new ArrayList<>();
        for (var line : boxes.entrySet()) {
            List<int[]> bs = line.getValue();
            int l = bs.stream().mapToInt(b -> b[0]).min().orElse(0);
            int t = bs.stream().mapToInt(b -> b[1]).min().orElse(0);
            int r = bs.stream().mapToInt(b -> b[0] + b[2]).max().orElse(0);
            int bottom = bs.stream().mapToInt(b -> b[1] + b[3]).max().orElse(0);
            if (r - l <= 0 || bottom - t < TURNED_RATIO * (r - l)) continue;
            List<String> words = texts.get(line.getKey());
            List<Word> turned = new ArrayList<>(bs.size());
            for (int i = 0; i < bs.size(); i++) {
                int[] b = bs.get(i);
                turned.add(new Word(words.get(i), (double) b[0] / width, (double) b[1] / height,
                        (double) b[2] / width, (double) b[3] / height));
            }
            out.add(List.copyOf(turned));
        }
        return out;
    }
}
