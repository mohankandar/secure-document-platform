package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PageTurn;
import com.securedoc.platform.infrastructure.pdf.TempFileCleanup;
import com.securedoc.platform.infrastructure.pdf.WorkFolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Local/on-prem OCR adapter using the Tesseract CLI and TSV output.
 *
 * <p>The adapter never logs recognized text. Tesseract word boxes are normalized
 * into the provider-neutral OCR span model consumed by the hybrid PDF extractor.
 */
@Component
public class TesseractOcrAdapter implements OcrPort {

    private static final Logger log = LoggerFactory.getLogger(TesseractOcrAdapter.class);

    private final TesseractOcrProperties properties;
    /** Test seam: where the per-page temp folder is created (null = the work folder, task 0144). */
    private Path tempRoot;

    public TesseractOcrAdapter(TesseractOcrProperties properties) {
        this.properties = Objects.requireNonNull(properties);
    }

    void useTempRoot(Path root) {
        this.tempRoot = root;
    }

    /**
     * Task 0164 (owner D8): the page is turned upright before Tesseract reads it (deskew, {@link PageStraightener}),
     * and the words' places are put back on the page as it is. A page read poorly is asked for its orientation (a page
     * on its side or upside down); when Tesseract is sure of a quarter turn, the page is read that way too and the
     * better reading is kept. An upright page is read from the bytes as given, exactly as before.
     */
    @Override
    public OcrPageOutput recognize(OcrPageInput input) {
        BufferedImage page = decode(input.imageBytes());
        if (page == null) return read(input);
        PageStraightener.Straightened upright = PageStraightener.straighten(page);
        OcrPageOutput out = read(input, upright);
        if (out.confidence() < properties.getMinimumPageConfidence()) {
            int quarter = quarterTurn(page);
            if (quarter != 0) {
                BufferedImage turned = PageStraightener.turn(page, quarter);
                PageTurn first = new PageTurn(quarter, page.getWidth(), page.getHeight(), turned.getWidth(),
                        turned.getHeight());
                OcrPageOutput other = onPage(read(input, PageStraightener.straighten(turned)), first);
                log.info("OCR_PAGE_ORIENTATION page={} quarterTurn={} confidenceBefore={} confidenceTurned={}",
                        input.pageNumber(), quarter, String.format(java.util.Locale.ROOT, "%.3f", out.confidence()),
                        String.format(java.util.Locale.ROOT, "%.3f", other.confidence()));
                DebugTrace.record(input.pageNumber(), "ocr.quarterTurn",
                        DebugTrace.data("quarterTurn", quarter,
                                "confidenceBefore", out.confidence(), "confidenceTurned", other.confidence(),
                                "kept", other.confidence() > out.confidence() ? "turned" : "as given"));
                if (other.confidence() > out.confidence()) out = other;
            }
        }
        return out;
    }

    /** The page as Tesseract reads it once turned upright, with its places on the page as given. */
    private OcrPageOutput read(OcrPageInput input, PageStraightener.Straightened upright) {
        if (!upright.turn().turned()) return read(input);
        log.debug("OCR_PAGE_STRAIGHTENED page={} degrees={}", input.pageNumber(),
                String.format(java.util.Locale.ROOT, "%.1f", upright.turn().degrees()));
        byte[] straightened = png(upright.image());
        if (DebugTrace.on()) {
            // Task 0181: the development debug trace keeps the page as straightened.
            DebugTrace.image(input.pageNumber(), "straightened", straightened);
            DebugTrace.record(input.pageNumber(), "ocr.straightened",
                    DebugTrace.data("degrees", upright.turn().degrees()));
        }
        OcrPageOutput out = read(new OcrPageInput(input.pageNumber(), straightened, "image/png",
                upright.image().getWidth(), upright.image().getHeight()));
        return onPage(out, upright.turn());
    }

    /** The words' places read on a turned image, put back on the page. */
    static OcrPageOutput onPage(OcrPageOutput out, PageTurn turn) {
        if (!turn.turned()) return out;
        List<OcrTextSpan> spans = new ArrayList<>(out.spans().size());
        for (OcrTextSpan span : out.spans()) {
            double[] b = turn.toPage(span.left(), span.top(), span.width(), span.height());
            spans.add(new OcrTextSpan(span.startOffset(), span.endOffset(), b[0], b[1], b[2], b[3], span.confidence()));
        }
        return new OcrPageOutput(out.text(), spans, out.confidence());
    }

    private static BufferedImage decode(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    private static byte[] png(BufferedImage image) {
        try {
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", png)) throw new IOException("not written");
            return png.toByteArray();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Below this, Tesseract's orientation answer is not trusted (its own scale; about 2 is a clear answer). */
    static final double ORIENTATION_MIN_CONFIDENCE = 2.0;

    /**
     * Task 0164: the quarter turn (90, 180 or 270 degrees, clockwise) that sets the page upright, by Tesseract's
     * orientation detection; 0 when the page is upright, Tesseract is unsure, or the detection is not installed or
     * fails (the page is then read as it is).
     */
    public int quarterTurn(BufferedImage page) {
        Path tempDir = null;
        try {
            tempDir = tempRoot == null ? WorkFolder.newDirectory("securedoc-osd-")
                    : Files.createTempDirectory(tempRoot, "securedoc-osd-");
            Path imagePath = tempDir.resolve("page.png");
            Files.write(imagePath, png(page));
            Process process = new ProcessBuilder(List.of(properties.getExecutable(), imagePath.toString(), "stdout",
                    "--psm", "0")).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] answer;
            try (InputStream in = process.getInputStream()) {
                answer = in.readNBytes(4096);
            }
            if (!process.waitFor(Math.max(1, properties.getTimeoutSeconds()), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return 0;
            }
            if (process.exitValue() != 0) return 0;
            return quarterTurn(new String(answer, StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        } catch (IOException | RuntimeException failed) {
            log.debug("OCR_ORIENTATION_NOT_KNOWN failureType={}", failed.getClass().getSimpleName());
            return 0;
        } finally {
            TempFileCleanup.deleteTreeQuietly(tempDir, "OCR");
        }
    }

    /** Reads Tesseract's orientation answer ("Rotate: 90", "Orientation confidence: 7.5"). */
    static int quarterTurn(String answer) {
        int rotate = 0;
        double confidence = 0;
        for (String line : answer.split("\\R")) {
            String[] parts = line.split(":", 2);
            if (parts.length < 2) continue;
            try {
                if (parts[0].trim().equals("Rotate")) rotate = Integer.parseInt(parts[1].trim());
                if (parts[0].trim().equals("Orientation confidence")) confidence = Double.parseDouble(parts[1].trim());
            } catch (NumberFormatException notANumber) {
                return 0;
            }
        }
        return (rotate == 90 || rotate == 180 || rotate == 270) && confidence >= ORIENTATION_MIN_CONFIDENCE ? rotate : 0;
    }

    /** One Tesseract reading of the image as given. */
    OcrPageOutput read(OcrPageInput input) {
        Path tempDir = null;
        try {
            tempDir = tempRoot == null
                    ? WorkFolder.newDirectory("securedoc-ocr-")
                    : Files.createTempDirectory(tempRoot, "securedoc-ocr-");
            Path imagePath = tempDir.resolve("page.png");
            Path outputBase = tempDir.resolve("result");
            Files.write(imagePath, input.imageBytes());

            List<String> command = List.of(
                    properties.getExecutable(),
                    imagePath.toString(),
                    outputBase.toString(),
                    "-l", properties.getLanguage(),
                    "--psm", Integer.toString(properties.getPageSegmentationMode()),
                    "tsv"
            );

            Process process = new ProcessBuilder(command)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();

            boolean completed = process.waitFor(
                    Math.max(1, properties.getTimeoutSeconds()), TimeUnit.SECONDS);
            if (!completed) {
                process.destroyForcibly();
                log.warn("OCR_PROCESS_FAILED reasonCode=OCR_TIMEOUT timeoutSeconds={}",
                        Math.max(1, properties.getTimeoutSeconds()));
                throw onPage(input, TechnicalFailureCode.OCR_TIMEOUT, true, "OCR provider timed out", null);
            }
            int exitStatus = process.exitValue();
            if (exitStatus != 0) {
                // Task 0023 C7 (#110): the cause is usually the install (language data, option), not the
                // document. Log the exit status for IT; stderr stays discarded because it can echo input.
                log.warn("OCR_PROCESS_FAILED reasonCode=OCR_NON_ZERO_EXIT exitStatus={} language={} psm={}",
                        exitStatus, properties.getLanguage(), properties.getPageSegmentationMode());
                throw onPage(input, TechnicalFailureCode.OCR_PROCESS_FAILED, false, "OCR provider returned a non-zero exit status", null);
            }

            Path tsv = Path.of(outputBase + ".tsv");
            if (!Files.isRegularFile(tsv)) {
                log.warn("OCR_PROCESS_FAILED reasonCode=OCR_OUTPUT_MISSING");
                throw onPage(input, TechnicalFailureCode.OCR_PROCESS_FAILED, false, "OCR provider did not produce expected output", null);
            }

            return parseTsv(Files.readAllLines(tsv, StandardCharsets.UTF_8),
                    input.pixelWidth(), input.pixelHeight());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("OCR_PROCESS_FAILED reasonCode=OCR_INTERRUPTED");
            throw onPage(input, TechnicalFailureCode.OCR_PROCESS_FAILED, false, "OCR processing interrupted", e);
        } catch (IOException e) {
            // The exception message can hold the executable path or a temp path: log the type only.
            log.warn("OCR_PROCESS_FAILED reasonCode=OCR_UNAVAILABLE failureType={}", e.getClass().getSimpleName());
            throw onPage(input, TechnicalFailureCode.OCR_UNAVAILABLE, false, "OCR provider could not be executed", e);
        } finally {
            // Task 0023 B9 (#370): the folder holds the page image and the recognized text.
            TempFileCleanup.deleteTreeQuietly(tempDir, "OCR");
        }
    }

    /** Task 0039: every failure carries the page number it happened on, and nothing else about the page. */
    private static OcrProcessingException onPage(OcrPageInput input, TechnicalFailureCode code, boolean retryable,
                                                 String safeMessage, Throwable cause) {
        return new OcrProcessingException(code, retryable, safeMessage, cause, null, input.pageNumber());
    }

    OcrPageOutput parseTsv(List<String> lines, int pixelWidth, int pixelHeight) {
        List<WordRow> words = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.isBlank()) {
                continue;
            }
            String[] cols = line.split("\\t", 12);
            if (cols.length < 12 || !"5".equals(cols[0])) {
                continue;
            }

            String text = cols[11] == null ? "" : cols[11].strip();
            if (text.isBlank()) {
                continue;
            }

            int block = parseInt(cols[2]);
            int paragraph = parseInt(cols[3]);
            int lineNumber = parseInt(cols[4]);
            int wordNumber = parseInt(cols[5]);
            int left = parseInt(cols[6]);
            int top = parseInt(cols[7]);
            int width = parseInt(cols[8]);
            int height = parseInt(cols[9]);
            double confidence = normalizeConfidence(cols[10]);

            if (width <= 0 || height <= 0) {
                continue;
            }
            words.add(new WordRow(block, paragraph, lineNumber, wordNumber,
                    left, top, width, height, confidence, text));
        }

        // Tesseract's logical block order is not reliable for forms. On a scanned two-column
        // form it can emit every label first and every value afterwards, even though each label
        // and value are on the same visual row. That destroys semantic context for fields such as
        // SSN, DOB and credit score. Rebuild reading order from page geometry instead: cluster
        // words that occupy the same visual row, then read each row left-to-right.
        List<VisualLine> visualLines = buildVisualLines(words);

        StringBuilder text = new StringBuilder();
        List<OcrTextSpan> spans = new ArrayList<>();
        double confidenceSum = 0.0;
        int confidenceCount = 0;

        boolean firstLine = true;
        for (VisualLine visualLine : visualLines) {
            if (!firstLine) {
                text.append('\n');
            }
            firstLine = false;

            boolean firstWord = true;
            for (WordRow word : visualLine.words()) {
                if (!firstWord) {
                    text.append(' ');
                }
                firstWord = false;

                int start = text.length();
                text.append(word.text());
                int end = text.length();

                double left = clamp((double) word.left() / pixelWidth);
                double top = clamp((double) word.top() / pixelHeight);
                double width = clamp((double) word.width() / pixelWidth);
                double height = clamp((double) word.height() / pixelHeight);
                if (left + width > 1.0) width = Math.max(0.0, 1.0 - left);
                if (top + height > 1.0) height = Math.max(0.0, 1.0 - top);

                if (width > 0.0 && height > 0.0) {
                    spans.add(new OcrTextSpan(start, end, left, top, width, height, word.confidence()));
                }

                // Task 0164 (audit R-OCR mean): every word counts, a word Tesseract scored 0 or -1 as 0, so a page full
                // of unreadable words does not read as a clear page.
                confidenceSum += Math.max(0.0, word.confidence());
                confidenceCount++;
            }
        }

        double confidence = confidenceCount == 0 ? 0.0 : confidenceSum / confidenceCount;
        return new OcrPageOutput(text.toString(), spans, clamp(confidence));
    }


    /**
     * Reconstructs OCR reading order from visual geometry rather than Tesseract block order.
     * This is deliberately page-layout neutral: it does not know anything about SSNs, DOBs,
     * cards or scores. It only preserves label/value adjacency for ordinary forms and tables.
     *
     * <p>Task 0168: built from Tesseract's own lines, never word by word. Tesseract follows a sloping scan line; a row
     * band that grew with every word (the earlier rebuild) soon spanned two text rows on a slope and then took in the
     * next row's words too, so a whole paragraph became one line with its rows interleaved, and no rule saw
     * "born &lt;date&gt;" or "ending in &lt;four&gt;" (v6's sloping credit authorisations). Now each Tesseract line stays
     * whole, and lines of different blocks join one visual row only as {@link #rowGap} allows.</p>
     */
    private List<VisualLine> buildVisualLines(List<WordRow> words) {
        if (words.isEmpty()) {
            return List.of();
        }

        java.util.Map<String, Piece> byTesseractLine = new java.util.LinkedHashMap<>();
        for (WordRow word : words) {
            byTesseractLine.computeIfAbsent(word.block() + ":" + word.paragraph() + ":" + word.line(),
                    key -> new Piece()).add(word);
        }
        List<Piece> pieces = new ArrayList<>(byTesseractLine.values());
        for (Piece piece : pieces) piece.sortLeftToRight();
        pieces.sort(Comparator.comparingDouble(Piece::leftCenter).thenComparingInt(Piece::left));

        List<VisualLine> lines = new ArrayList<>();
        for (Piece piece : pieces) {
            VisualLine best = null;
            double bestGap = Double.MAX_VALUE;
            for (VisualLine line : lines) {
                double gap = rowGap(line, piece);
                if (gap < bestGap) {
                    best = line;
                    bestGap = gap;
                }
            }
            if (best == null) {
                lines.add(new VisualLine(piece));
            } else {
                best.add(piece);
            }
        }

        lines.sort(Comparator.comparingDouble(VisualLine::leftCenter).thenComparingInt(VisualLine::top));
        return lines;
    }

    /**
     * Task 0168: how far {@code piece} (one Tesseract line) lies from where {@code line} runs on, as a share of the
     * taller word; {@link Double#MAX_VALUE} when they are not one visual row: they overlap across the page (two rows of
     * one column), or their nearer ends, each carried on along its own line's slope, are further apart than the one
     * "same row" tolerance (task 0162, owner D4: {@code PageRows.CENTRE_TOLERANCE} of the taller height).
     */
    static double rowGap(VisualLine line, Piece piece) {
        Piece near = null;
        int nearGap = Integer.MAX_VALUE;
        for (Piece other : line.pieces()) {
            int gap = Math.max(other.left(), piece.left()) - Math.min(other.right(), piece.right());
            if (gap < 0) return Double.MAX_VALUE;
            if (gap < nearGap) {
                near = other;
                nearGap = gap;
            }
        }
        if (near == null) return Double.MAX_VALUE;
        boolean pieceIsRight = piece.left() >= near.right();
        WordRow end = pieceIsRight ? near.last() : near.first();
        WordRow start = pieceIsRight ? piece.first() : piece.last();
        double x = pieceIsRight ? start.left() : start.right();
        double xEnd = pieceIsRight ? end.right() : end.left();
        double byLine = end.verticalCenter() + near.slope() * (x - xEnd);
        double byPiece = start.verticalCenter() + piece.slope() * (xEnd - x);
        double taller = Math.max(end.height(), start.height());
        double gap = Math.min(Math.abs(start.verticalCenter() - byLine), Math.abs(end.verticalCenter() - byPiece));
        return gap <= com.securedoc.platform.application.detection.ownlabel.PageRows.CENTRE_TOLERANCE * taller
                ? gap / taller : Double.MAX_VALUE;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static double normalizeConfidence(String value) {
        try {
            double raw = Double.parseDouble(value);
            if (raw < 0.0) {
                return 0.0;
            }
            return clamp(raw / 100.0);
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private static double clamp(double value) {
        if (value < 0.0) return 0.0;
        if (value > 1.0) return 1.0;
        return value;
    }

    private record WordRow(int block, int paragraph, int line, int word,
                           int left, int top, int width, int height,
                           double confidence, String text) {
        int bottom() {
            return top + height;
        }

        double verticalCenter() {
            return top + (height / 2.0);
        }

        int right() {
            return left + width;
        }

        double horizontalCenter() {
            return left + (width / 2.0);
        }

        /** Position only: the OCR word may be a found value (task 0015). */
        @Override
        public String toString() {
            return "WordRow[block=" + block + ", line=" + line + ", word=" + word + "]";
        }
    }

    /** Task 0168: one Tesseract line, its words left to right. */
    static final class Piece {
        private final List<WordRow> words = new ArrayList<>();

        void add(WordRow word) {
            words.add(word);
        }

        void sortLeftToRight() {
            words.sort(Comparator.comparingInt(WordRow::left));
        }

        WordRow first() {
            return words.get(0);
        }

        WordRow last() {
            return words.get(words.size() - 1);
        }

        int left() {
            return first().left();
        }

        int right() {
            int right = 0;
            for (WordRow w : words) right = Math.max(right, w.right());
            return right;
        }

        double leftCenter() {
            return first().verticalCenter();
        }

        /** Rise per pixel along the line, from its first and last word; 0 for one word. */
        double slope() {
            double run = last().horizontalCenter() - first().horizontalCenter();
            return words.size() < 2 || run <= 0 ? 0.0 : (last().verticalCenter() - first().verticalCenter()) / run;
        }
    }

    /** One visual row: Tesseract lines side by side, read left to right. */
    private static final class VisualLine {
        private final List<Piece> pieces = new ArrayList<>();

        private VisualLine(Piece first) {
            pieces.add(first);
        }

        void add(Piece piece) {
            pieces.add(piece);
            pieces.sort(Comparator.comparingInt(Piece::left));
        }

        List<Piece> pieces() {
            return pieces;
        }

        List<WordRow> words() {
            List<WordRow> words = new ArrayList<>();
            for (Piece piece : pieces) words.addAll(piece.words);
            return words;
        }

        int top() {
            int top = Integer.MAX_VALUE;
            for (Piece piece : pieces) for (WordRow w : piece.words) top = Math.min(top, w.top());
            return top;
        }

        double leftCenter() {
            return pieces.get(0).leftCenter();
        }
    }
}
