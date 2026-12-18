package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.PageTurn;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.infrastructure.ocr.PageStraightener;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrAdapter;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Task 0064: one page as an image, in memory only (the same rendering the redaction draws its boxes on).
 *
 * <p>Task 0164 (owner D8, and owner 2 Dec 08:07, option a): the image the vision model sees is turned only by a quarter
 * turn, when Tesseract's orientation detection is sure the page lies on its side or upside down (and OCR confirms it).
 * It is not deskewed: on a straightened image the model put credit-score boxes a table row high (v6, v6b), so only
 * OCR deskews. The image carries its {@link PageTurn}, so the model's boxes are put back on the page.
 * A check line is only taken where OCR reads machine-readable evidence on it (an ABA-valid routing number or the
 * line's own symbols).</p>
 */
@Component
public class PdfPageImageAdapter implements PageImagePort {

    private static final Logger log = LoggerFactory.getLogger(PdfPageImageAdapter.class);

    /** About 200 dpi of a letter page: what the line's shape needs. */
    private static final int CHECK_LINE_LONG_SIDE = 2200;

    /** Null: no orientation check and no OCR of a check line (the line is taken on its shape, as before 0164). */
    private final TesseractOcrAdapter tesseract;

    /** Without Tesseract: no turn at all. */
    public PdfPageImageAdapter() {
        this(null);
    }

    @Autowired
    public PdfPageImageAdapter(TesseractOcrAdapter tesseract) {
        this.tesseract = tesseract;
    }

    @Override
    public List<CheckLine> checkLines(InputStream pdf, int page) throws IOException {
        try (PdfBoxTempFileSupport.StagedPdf staged =
                     PdfBoxTextExtractionAdapter.stageForProcessing(pdf, "lexavault-check-line-")) {
            PDDocument document = staged.document();
            PDRectangle box = document.getPage(page - 1).getCropBox();
            float longPoints = Math.max(1f, Math.max(box.getWidth(), box.getHeight()));
            BufferedImage image = new PDFRenderer(document)
                    .renderImageWithDPI(page - 1, CHECK_LINE_LONG_SIDE * 72f / longPoints, ImageType.GRAY);
            try {
                List<CheckLine> lines = new ArrayList<>();
                for (CheckLineFinder.Line line : CheckLineFinder.find(image)) {
                    if (tesseract != null && !machineReadable(image, line, page)) {
                        // Task 0164 (audit M17): a line-shaped row without the line's evidence is not a check line.
                        log.info("CHECK_LINE_NOT_TAKEN page={} reason=NO_MICR_EVIDENCE", page);
                        continue;
                    }
                    lines.add(new CheckLine(line.routing(), line.account()));
                }
                return lines;
            } finally {
                image.flush();
            }
        }
    }

    /** Task 0379: about 300 dpi of a letter page, enough for the PDF417 on a licence. */
    private static final int BARCODE_LONG_SIDE = 3300;

    @Override
    public List<Barcode> decodingBarcodes(InputStream pdf, int page) throws IOException {
        try (PdfBoxTempFileSupport.StagedPdf staged =
                     PdfBoxTextExtractionAdapter.stageForProcessing(pdf, "lexavault-barcode-")) {
            PDDocument document = staged.document();
            PDRectangle box = document.getPage(page - 1).getCropBox();
            float longPoints = Math.max(1f, Math.max(box.getWidth(), box.getHeight()));
            BufferedImage image = new PDFRenderer(document)
                    .renderImageWithDPI(page - 1, BARCODE_LONG_SIDE * 72f / longPoints, ImageType.GRAY);
            try {
                return BarcodeFormats.decoding(image);
            } finally {
                image.flush();
            }
        }
    }

    /** The line's row, read by OCR, holds an ABA-valid routing number or one of the line's own symbols. */
    private boolean machineReadable(BufferedImage image, CheckLineFinder.Line line, int page) {
        BoundingBox r = line.routing(), a = line.account();
        double left = Math.min(r.left(), a.left()), right = Math.max(r.left() + r.width(), a.left() + a.width());
        double top = Math.min(r.top(), a.top()), bottom = Math.max(r.top() + r.height(), a.top() + a.height());
        double pad = (bottom - top) * 0.6;
        int x0 = (int) Math.max(0, Math.floor((left - 0.02) * image.getWidth()));
        int x1 = (int) Math.min(image.getWidth(), Math.ceil((right + 0.02) * image.getWidth()));
        int y0 = (int) Math.max(0, Math.floor((top - pad) * image.getHeight()));
        int y1 = (int) Math.min(image.getHeight(), Math.ceil((bottom + pad) * image.getHeight()));
        if (x1 - x0 < 8 || y1 - y0 < 8) return false;
        BufferedImage strip = image.getSubimage(x0, y0, x1 - x0, y1 - y0);
        try {
            OcrPort.OcrPageOutput read = tesseract.recognize(new OcrPort.OcrPageInput(page, png(strip), "image/png",
                    strip.getWidth(), strip.getHeight()));
            return micrEvidence(read.text());
        } catch (IOException | RuntimeException notRead) {
            // Not read: the evidence is not there, and the model's own items stay (nothing is dropped for a line).
            return false;
        }
    }

    private static final Pattern DIGIT_RUN = Pattern.compile("\\d{9,}");
    private static final Pattern MICR_SYMBOLS = Pattern.compile("[⑆⑇⑈⑉]");

    /**
     * Task 0164: a check line's evidence in its text: a MICR symbol (transit, amount, on-us, dash), or nine digits in a
     * row that pass the ABA routing check (3-7-1 weights).
     */
    static boolean micrEvidence(String text) {
        if (text == null) return false;
        if (MICR_SYMBOLS.matcher(text).find()) return true;
        Matcher run = DIGIT_RUN.matcher(text);
        while (run.find()) {
            String digits = run.group();
            for (int i = 0; i + 9 <= digits.length(); i++) {
                if (abaValid(digits.substring(i, i + 9))) return true;
            }
        }
        return false;
    }

    static boolean abaValid(String nine) {
        if (nine.length() != 9 || nine.chars().allMatch(c -> c == '0')) return false;
        int[] w = {3, 7, 1};
        int sum = 0;
        for (int i = 0; i < 9; i++) sum += (nine.charAt(i) - '0') * w[i % 3];
        return sum % 10 == 0;
    }

    @Override
    public PageImage render(InputStream pdf, int page, int longSidePixels) throws IOException {
        try (PdfBoxTempFileSupport.StagedPdf staged =
                     PdfBoxTextExtractionAdapter.stageForProcessing(pdf, "lexavault-vision-page-")) {
            PDDocument document = staged.document();
            PDRectangle box = document.getPage(page - 1).getCropBox();
            float longPoints = Math.max(1f, Math.max(box.getWidth(), box.getHeight()));
            BufferedImage image = new PDFRenderer(document)
                    .renderImageWithDPI(page - 1, longSidePixels * 72f / longPoints, ImageType.RGB);
            BufferedImage seen = image;
            try {
                int quarter = tesseract == null ? 0 : confirmedQuarterTurn(image, page);
                PageTurn turn = PageTurn.none(image.getWidth(), image.getHeight());
                if (quarter != 0) {
                    // Owner 2 Dec (option a): a quarter turn only; the model is not shown a deskewed page.
                    seen = PageStraightener.turn(image, quarter);
                    turn = new PageTurn(quarter, image.getWidth(), image.getHeight(), seen.getWidth(), seen.getHeight());
                    log.info("VISION_PAGE_TURNED page={} quarterTurn={}", page, quarter);
                }
                return new PageImage(png(seen), seen.getWidth(), seen.getHeight(), turn);
            } finally {
                image.flush();
                seen.flush();
            }
        }
    }

    /** Upside down: OCR must read the turned page this much better (mean word confidence) before it is turned. */
    static final double TURN_MIN_GAIN = 0.10;
    /** On its side: at least this share of the words OCR reads (4 or more characters) stand upright (taller than wide). */
    static final double SIDEWAYS_WORDS = 0.6;

    /**
     * Task 0164: Tesseract's orientation answer alone is not trusted on a vision image (on v6b it turned all three
     * upright passport copies upside down). Each turn is confirmed by OCR of the image as it is: upside down only when
     * OCR reads the turned image clearly better; on its side (Tesseract reads sideways rows almost as well) only when most
     * of the words it reads stand upright on the image, as words of a page on its side do.
     */
    private int confirmedQuarterTurn(BufferedImage image, int page) {
        int quarter = tesseract.quarterTurn(image);
        if (quarter == 0) return 0;
        try {
            OcrPort.OcrPageOutput asIs = tesseract.recognize(new OcrPort.OcrPageInput(page, png(image), "image/png",
                    image.getWidth(), image.getHeight()));
            boolean confirmed;
            String measure;
            if (quarter == 180) {
                BufferedImage turned = PageStraightener.turn(image, quarter);
                double after = tesseract.recognize(new OcrPort.OcrPageInput(page, png(turned), "image/png",
                        turned.getWidth(), turned.getHeight())).confidence();
                confirmed = after >= asIs.confidence() + TURN_MIN_GAIN;
                measure = String.format(Locale.ROOT, "confidenceAsIs=%.3f confidenceTurned=%.3f", asIs.confidence(), after);
            } else {
                double share = uprightWords(asIs, image.getWidth(), image.getHeight());
                confirmed = share >= SIDEWAYS_WORDS;
                measure = String.format(Locale.ROOT, "uprightWordShare=%.2f", share);
            }
            log.info("VISION_PAGE_ORIENTATION page={} quarterTurn={} {} turned={}", page, quarter, measure, confirmed);
            return confirmed ? quarter : 0;
        } catch (IOException | RuntimeException notRead) {
            return 0;
        }
    }

    /** The share of words of 4 or more characters whose box is taller than wide on the image; 0 when there are none. */
    static double uprightWords(OcrPort.OcrPageOutput read, int width, int height) {
        int words = 0, upright = 0;
        for (OcrPort.OcrTextSpan span : read.spans()) {
            if (span.endOffset() - span.startOffset() < 4) continue;
            words++;
            if (span.height() * height > span.width() * width) upright++;
        }
        return words == 0 ? 0 : upright / (double) words;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", png)) throw new IOException("The page image could not be written");
        return png.toByteArray();
    }
}
