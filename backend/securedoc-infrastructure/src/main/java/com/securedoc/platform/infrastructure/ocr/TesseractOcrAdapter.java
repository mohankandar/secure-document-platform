package com.securedoc.platform.infrastructure.ocr;

import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceClient;
import com.securedoc.platform.infrastructure.ocr.readingservice.ReadingServiceProperties;
import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PageTurn;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.infrastructure.pdf.TempFileCleanup;
import com.securedoc.platform.infrastructure.pdf.WorkFolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Local/on-prem OCR adapter using the Tesseract CLI and TSV output.
 *
 * <p>The adapter never logs recognized text. Tesseract word boxes are normalized
 * into the provider-neutral OCR span model consumed by the hybrid PDF extractor.
 *
 * <p>Task 0218: when this thread's reading is {@link ReadingEngine#PYTHON} ({@link ReadingScope}), the words of each
 * image come from the reading service ({@link ReadingServiceClient}) instead of the Tesseract command; straightening,
 * the quarter turn (its orientation check stays the command's), the sparse second reading and the page built from the
 * words are the same on both paths. Task 0270 (owner 7 Dec 07:13): a page the service does not read is not read by the
 * command instead; it fails ({@code READING_NOT_READ}) and its case waits for the service.
 */
@Component
public class TesseractOcrAdapter implements OcrPort {

    private static final Logger log = LoggerFactory.getLogger(TesseractOcrAdapter.class);

    private final TesseractOcrProperties properties;
    /** Test seam: where the per-page temp folder is created (null = the work folder, task 0144). */
    private Path tempRoot;

    /** Task 0218: the reading service, or null when there is none (then every page is read by the command). */
    private final ReadingServiceClient readingService;

    public TesseractOcrAdapter(TesseractOcrProperties properties) {
        this(properties, (ReadingServiceClient) null);
    }

    /**
     * The adapter Spring builds. Task 0270 (owner 7 Dec 07:13, the standard fallback removed): while the reading service
     * is down its health is asked at every page ({@link #RECHECK_WHILE_DOWN}).
     */
    @Autowired
    public TesseractOcrAdapter(TesseractOcrProperties properties, ReadingServiceProperties reading) {
        this(properties, client(properties, reading, RECHECK_WHILE_DOWN));
    }

    /** The reading service's client ({@code recheck}: how often its health is asked while it is down), or null. */
    static ReadingServiceClient client(TesseractOcrProperties properties, ReadingServiceProperties reading,
                                       java.time.Duration recheck) {
        return reading == null || reading.getUrl().isBlank() ? null : new ReadingServiceClient(reading.getUrl(),
                java.time.Duration.ofMillis(Math.max(100, reading.getConnectTimeoutMs())),
                java.time.Duration.ofSeconds(Math.max(1, properties.getTimeoutSeconds())), java.time.Clock.systemUTC(),
                recheck, reading.isCleanUp()).withTurnedText(reading.isTurnedText()).expectEngine(reading.getEngine());
    }

    TesseractOcrAdapter(TesseractOcrProperties properties, ReadingServiceClient readingService) {
        this.properties = Objects.requireNonNull(properties);
        this.readingService = readingService;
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
        return recognize(input, false);
    }

    /**
     * Task 0177: as {@link #recognize(OcrPageInput)}, and Tesseract reads the page a second time as sparse text
     * ({@link #SPARSE_TEXT_PSM}); the words it finds where the first reading found none join the page
     * ({@link #parseTsv(List, List, int, int)}).
     */
    @Override
    public OcrPageOutput recognizeWithSparseText(OcrPageInput input) {
        return recognize(input, true);
    }

    private OcrPageOutput recognize(OcrPageInput input, boolean sparseToo) {
        BufferedImage page = decode(input.imageBytes());
        if (page == null) return read(input, sparseToo);
        PageStraightener.Straightened upright = PageStraightener.straighten(page);
        OcrPageOutput out = read(input, upright, sparseToo);
        boolean sideways = properties.isPageTurn() && mostlyTall(out.spans(), page.getWidth(), page.getHeight());
        if (out.confidence() < properties.getMinimumPageConfidence() || sideways) {
            int quarter = quarterTurn(page);
            if (quarter != 0) {
                BufferedImage turned = PageStraightener.turn(page, quarter);
                PageTurn first = new PageTurn(quarter, page.getWidth(), page.getHeight(), turned.getWidth(),
                        turned.getHeight());
                OcrPageOutput other = onPage(properties.isPageTurn() ? readTurned(input, turned, sparseToo)
                        : read(input, PageStraightener.straighten(turned), sparseToo), first);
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

    /** Fewer words than this never make a page look sideways. */
    static final int SIDEWAYS_MIN_WORDS = 12;

    /**
     * Most words read are taller than wide: on a page lying sideways the reading finds single letters in tall boxes,
     * often at a confidence above the minimum. Upright text reads as words wider than tall. Boxes are fractions of the
     * page, so they are compared in pixels.
     */
    static boolean mostlyTall(List<OcrTextSpan> spans, int pixelWidth, int pixelHeight) {
        if (spans.size() < SIDEWAYS_MIN_WORDS) return false;
        long tall = spans.stream().filter(s -> s.height() * pixelHeight > s.width() * pixelWidth).count();
        return tall * 3 > spans.size() * 2;
    }

    /**
     * The page turned a quarter or half turn, read as turned (and straightened if it is also skewed), with its places
     * on the turned page.
     */
    private OcrPageOutput readTurned(OcrPageInput input, BufferedImage turned, boolean sparseToo) {
        PageStraightener.Straightened upright = PageStraightener.straighten(turned);
        if (upright.turn().turned()) return read(input, upright, sparseToo);
        return read(new OcrPageInput(input.pageNumber(), png(turned), "image/png", turned.getWidth(),
                turned.getHeight()), sparseToo);
    }

    /** The page as Tesseract reads it once turned upright, with its places on the page as given. */
    private OcrPageOutput read(OcrPageInput input, PageStraightener.Straightened upright, boolean sparseToo) {
        if (!upright.turn().turned()) return read(input, sparseToo);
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
                upright.image().getWidth(), upright.image().getHeight()), sparseToo);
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
        return new OcrPageOutput(out.text(), spans, out.confidence(), out.reader());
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
        return read(input, false);
    }

    /**
     * Task 0177: Tesseract's sparse-text mode ("find as much text as possible in no particular order"). On an ID card the
     * page-layout mode may leave out the column of small field codes beside the photo; this mode reads them.
     */
    static final int SPARSE_TEXT_PSM = 11;

    /** Tesseract's page mode for one uniform block of text. */
    static final int BLOCK_PSM = 6;

    /**
     * One Tesseract reading of the image as a single block of text, as it lies (not straightened, not turned, never the
     * reading service): a check of whether a straight reading reads part of a page, not the page's own reading.
     */
    @Override
    public OcrPageOutput readBlock(OcrPageInput input) {
        Path tempDir = null;
        try {
            tempDir = tempRoot == null
                    ? WorkFolder.newDirectory("securedoc-ocr-")
                    : Files.createTempDirectory(tempRoot, "securedoc-ocr-");
            Path imagePath = tempDir.resolve("block.png");
            Files.write(imagePath, input.imageBytes());
            return parseTsv(tesseract(input, imagePath, tempDir.resolve("block"), BLOCK_PSM), List.of(),
                    input.pixelWidth(), input.pixelHeight(), input.pageNumber());
        } catch (IOException e) {
            log.warn("OCR_PROCESS_FAILED reasonCode=OCR_UNAVAILABLE failureType={}", e.getClass().getSimpleName());
            throw onPage(input, TechnicalFailureCode.OCR_UNAVAILABLE, false, "OCR provider could not be executed", e);
        } finally {
            TempFileCleanup.deleteTreeQuietly(tempDir, "OCR");
        }
    }

    /**
     * One Tesseract reading of the image as given; with {@code sparseToo} a second, sparse-text reading adds the words
     * the first found none at. The second reading only adds: when it fails the page keeps the first reading.
     */
    OcrPageOutput read(OcrPageInput input, boolean sparseToo) {
        if (ReadingScope.current() == ReadingEngine.PYTHON) {
            OcrPageOutput byService = readByService(input, sparseToo);
            // Task 0263 part 2: counted for the document's reading (documents.reading; internal only).
            if (byService != null) {
                ReadingScope.readByService();
                return byService;
            }
            throw notRead(input); // Task 0270 (owner 7 Dec 07:13): never the standard reading instead
        } else {
            ReadingScope.readStandard();
        }
        Path tempDir = null;
        try {
            tempDir = tempRoot == null
                    ? WorkFolder.newDirectory("securedoc-ocr-")
                    : Files.createTempDirectory(tempRoot, "securedoc-ocr-");
            Path imagePath = tempDir.resolve("page.png");
            Files.write(imagePath, input.imageBytes());
            List<String> first = tesseract(input, imagePath, tempDir.resolve("result"),
                    properties.getPageSegmentationMode());
            List<String> sparse = List.of();
            if (sparseToo && properties.getPageSegmentationMode() != SPARSE_TEXT_PSM) {
                try {
                    sparse = tesseract(input, imagePath, tempDir.resolve("sparse"), SPARSE_TEXT_PSM);
                } catch (OcrProcessingException failed) {
                    // Only labels are lost: a value without its label goes to a person, it is never left readable.
                    log.warn("OCR_SPARSE_READ_FAILED page={} reasonCode={}", input.pageNumber(), failed.failureCode());
                }
            }
            return parseTsv(first, sparse, input.pixelWidth(), input.pixelHeight(), input.pageNumber());
        } catch (IOException e) {
            // The exception message can hold the executable path or a temp path: log the type only.
            log.warn("OCR_PROCESS_FAILED reasonCode=OCR_UNAVAILABLE failureType={}", e.getClass().getSimpleName());
            throw onPage(input, TechnicalFailureCode.OCR_UNAVAILABLE, false, "OCR provider could not be executed", e);
        } finally {
            // Task 0023 B9 (#370): the folder holds the page image and the recognized text.
            TempFileCleanup.deleteTreeQuietly(tempDir, "OCR");
        }
    }

    /**
     * Task 0218: the image's words from the reading service, built into the page as the command's are; null when the
     * service did not give a whole reading (then the caller reads the page by the command). Both readings come from the
     * service or neither does: a page never mixes the two.
     */
    private OcrPageOutput readByService(OcrPageInput input, boolean sparseToo) {
        try {
            if (readingService == null) throw new ReadingServiceClient.Unavailable("NOT_CONFIGURED");
            long started = System.nanoTime();
            ReadingServiceClient.Reading first = readingService.read(input.imageBytes(), input.imageMimeType(),
                    input.pixelWidth(), input.pixelHeight(), properties.getLanguage(),
                    properties.getPageSegmentationMode(), false);
            List<String> sparse = List.of();
            if (sparseToo && properties.getPageSegmentationMode() != SPARSE_TEXT_PSM) {
                sparse = readingService.read(input.imageBytes(), input.imageMimeType(), input.pixelWidth(),
                        input.pixelHeight(), properties.getLanguage(), SPARSE_TEXT_PSM, true).tsv();
            }
            long ms = (System.nanoTime() - started) / 1_000_000;
            log.debug("READING_SERVICE page={} engine={} version={} words={} ms={}", input.pageNumber(), first.engine(),
                    first.engineVersion(), first.words(), ms);
            DebugTrace.record(input.pageNumber(), "reading.service", DebugTrace.data("engine", first.engine(),
                    "engineVersion", first.engineVersion(), "words", first.words(), "ms", ms));
            return parseTsv(first.tsv(), sparse, input.pixelWidth(), input.pixelHeight(), input.pageNumber())
                    .readBy(com.securedoc.platform.application.reading.ReadingEngine.PYTHON);
        } catch (ReadingServiceClient.Unavailable unavailable) {
            log.warn("READING_NOT_READ page={} reason={} cause={} reading=NONE", input.pageNumber(),
                    unavailable.reason(), unavailable.causeName());
            DebugTrace.record(input.pageNumber(), "reading.fallback", DebugTrace.data("reason", unavailable.reason(),
                    "cause", unavailable.causeName()));
            return null;
        }
    }

    /** One Tesseract run at page mode {@code psm}: the TSV lines. */
    private List<String> tesseract(OcrPageInput input, Path imagePath, Path outputBase, int psm) {
        try {
            List<String> command = List.of(
                    properties.getExecutable(),
                    imagePath.toString(),
                    outputBase.toString(),
                    "-l", properties.getLanguage(),
                    "--psm", Integer.toString(psm),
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
                        exitStatus, properties.getLanguage(), psm);
                throw onPage(input, TechnicalFailureCode.OCR_PROCESS_FAILED, false, "OCR provider returned a non-zero exit status", null);
            }

            Path tsv = Path.of(outputBase + ".tsv");
            if (!Files.isRegularFile(tsv)) {
                log.warn("OCR_PROCESS_FAILED reasonCode=OCR_OUTPUT_MISSING");
                throw onPage(input, TechnicalFailureCode.OCR_PROCESS_FAILED, false, "OCR provider did not produce expected output", null);
            }

            return Files.readAllLines(tsv, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("OCR_PROCESS_FAILED reasonCode=OCR_INTERRUPTED");
            throw onPage(input, TechnicalFailureCode.OCR_PROCESS_FAILED, false, "OCR processing interrupted", e);
        } catch (IOException e) {
            // The exception message can hold the executable path or a temp path: log the type only.
            log.warn("OCR_PROCESS_FAILED reasonCode=OCR_UNAVAILABLE failureType={}", e.getClass().getSimpleName());
            throw onPage(input, TechnicalFailureCode.OCR_UNAVAILABLE, false, "OCR provider could not be executed", e);
        }
    }

    /** Task 0039: every failure carries the page number it happened on, and nothing else about the page. */
    private static OcrProcessingException onPage(OcrPageInput input, TechnicalFailureCode code, boolean retryable,
                                                 String safeMessage, Throwable cause) {
        return new OcrProcessingException(code, retryable, safeMessage, cause, null, input.pageNumber());
    }

    OcrPageOutput parseTsv(List<String> lines, int pixelWidth, int pixelHeight) {
        return parseTsv(lines, List.of(), pixelWidth, pixelHeight);
    }

    /** Task 0177: the sparse reading's Tesseract blocks are numbered after the first reading's, so lines never mix. */
    private static final int SPARSE_BLOCKS = 1_000_000;

    /** Task 0177: a sparse word read below this confidence is added only when it is a card's field code. */
    static final double SPARSE_MIN_CONFIDENCE = 0.50;
    /** Task 0177: a sparse word taller than this many times the page's middle word height is a mark, not text. */
    static final double SPARSE_MAX_HEIGHT = 2.0;
    /** An ID card's field code, alone or glued to its label: "3", "4d", "4aISs", "5DD", "3D0B". */
    private static final java.util.regex.Pattern FIELD_CODE =
            java.util.regex.Pattern.compile("\\d{1,2}[A-Za-z]?|\\d{1,2}[A-Za-z][A-Za-z0-9]{1,5}");

    /**
     * The page from the first reading's TSV {@code lines}, plus each word of the {@code sparse} reading (task 0177) that
     * stands where the first reading has no word (sharing less than {@link #SPARSE_OVERLAP} of the smaller box with
     * every first-reading word), is no taller than {@link #SPARSE_MAX_HEIGHT} times the first reading's middle word
     * height, and is read with at least {@link #SPARSE_MIN_CONFIDENCE} or is a field code (Tesseract scores a card's
     * small "4aISs" 0.05-0.14 although it reads it right). The rest is noise from pictures, stamps and lines (a tall
     * "a" read between "Soc. Sec. #" and its number cost the number its label). Added words join the same
     * reading-order rebuild, so a field code stands before its value in the text; the page confidence is the first
     * reading's.
     */
    OcrPageOutput parseTsv(List<String> lines, List<String> sparse, int pixelWidth, int pixelHeight) {
        return parseTsv(lines, sparse, pixelWidth, pixelHeight, DebugTrace.DOCUMENT);
    }

    OcrPageOutput parseTsv(List<String> lines, List<String> sparse, int pixelWidth, int pixelHeight,
                                   int pageNumber) {
        List<WordRow> words = wordRows(lines, 0, false);
        List<WordRow> first = List.copyOf(words);
        if (sparse.isEmpty()) return output(words, pixelWidth, pixelHeight);
        int[] heights = first.stream().mapToInt(WordRow::height).sorted().toArray();
        double maxHeight = heights.length == 0 ? Double.MAX_VALUE : heights[heights.length / 2] * SPARSE_MAX_HEIGHT;
        List<Map<String, Object>> traced = DebugTrace.on() ? new ArrayList<>() : null;
        for (WordRow extra : wordRows(sparse, SPARSE_BLOCKS, true)) {
            boolean clear = extra.confidence() >= SPARSE_MIN_CONFIDENCE || FIELD_CODE.matcher(extra.text()).matches();
            boolean low = extra.height() <= maxHeight;
            boolean free = first.stream().noneMatch(w -> overlaps(w, extra));
            if (clear && low && free) {
                words.add(extra);
            }
            if (traced != null) {
                traced.add(DebugTrace.data("text", extra.text(), "confidence", extra.confidence(),
                        "boxPx", List.of(extra.left(), extra.top(), extra.width(), extra.height()),
                        "outcome", clear && low && free ? "ADDED"
                                : !free ? "FIRST_READING_HAS_A_WORD_THERE" : !low ? "TOO_TALL" : "UNSURE"));
            }
        }
        if (traced != null) {
            // Task 0177 (design chat 10:00): the debug trace shows what the sparse second reading added, and why the
            // rest of its words were left out. Boxes in pixels of the image read (straightened when turned).
            DebugTrace.record(pageNumber, "ocr.sparseReading", DebugTrace.data("words", traced,
                    "added", traced.stream().filter(w -> "ADDED".equals(w.get("outcome"))).count()));
        }
        return output(words, pixelWidth, pixelHeight);
    }

    /** Task 0177: two boxes sharing more than this part of the smaller one are the same word read twice. */
    static final double SPARSE_OVERLAP = 0.3;

    private static boolean overlaps(WordRow a, WordRow b) {
        long w = Math.min(a.right(), b.right()) - (long) Math.max(a.left(), b.left());
        long h = Math.min(a.bottom(), b.bottom()) - (long) Math.max(a.top(), b.top());
        if (w <= 0 || h <= 0) return false;
        long smaller = Math.min((long) a.width() * a.height(), (long) b.width() * b.height());
        return w * h > SPARSE_OVERLAP * smaller;
    }

    private List<WordRow> wordRows(List<String> lines, int blockOffset, boolean added) {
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
            words.add(new WordRow(blockOffset + block, paragraph, lineNumber, wordNumber,
                    left, top, width, height, confidence, text, added));
        }
        return words;
    }

    private OcrPageOutput output(List<WordRow> words, int pixelWidth, int pixelHeight) {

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
                // of unreadable words does not read as a clear page. Task 0177: the sparse reading's words do not count.
                if (word.added()) continue;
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
        // Text printed sideways, read again turned by the reading service, comes back as one line whose words stand one
        // above the next. It keeps the order it was read in and stays a line of its own, after the page's upright lines:
        // sorted left to right or joined to a row, its words would be scattered and no rule would see the value.
        List<VisualLine> turned = new ArrayList<>();
        if (readingService != null && readingService.turnedText()) {
            for (java.util.Iterator<Piece> it = pieces.iterator(); it.hasNext(); ) {
                Piece piece = it.next();
                if (piece.stacked()) {
                    turned.add(new VisualLine(piece));
                    it.remove();
                }
            }
        }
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
        lines.addAll(turned);
        return lines;
    }

    /**
     * Task 0168: how far {@code piece} (one Tesseract line) lies from where {@code line} runs on, as a share of the
     * taller word; {@link Double#MAX_VALUE} when they are not one visual row: they overlap across the page (two rows of
     * one column), or their nearer ends, each carried on along its own line's slope, are further apart than the one
     * "same row" tolerance (task 0162, owner D4: {@code PageRows.CENTRE_TOLERANCE} of the taller height).
     */
    static double rowGap(VisualLine line, Piece piece) {
        // Task 0237: a small mark (a bar or a colon read as its own word, alone or at a piece's end) does not make an
        // overlap and is no end to measure from; the words that carry the row do. A reader that put the left bar of a
        // check's MICR line over the transit symbols split the line in two, and the account number lost its routing
        // number. Marks are measured against the tallest word of the row and the piece together. Where the row or the
        // piece is marks only, every word counts, as before.
        int tallest = piece.tallest();
        for (Piece other : line.pieces()) tallest = Math.max(tallest, other.tallest());
        List<WordRow> pieceWords = piece.body(tallest);
        Piece near = null;
        List<WordRow> nearWords = null;
        int nearGap = Integer.MAX_VALUE;
        boolean anyBody = false;
        for (Piece other : line.pieces()) {
            List<WordRow> otherWords = other.body(tallest);
            if (otherWords.isEmpty() || pieceWords.isEmpty()) continue;
            anyBody = true;
            int gap = Math.max(left(otherWords), left(pieceWords)) - Math.min(right(otherWords), right(pieceWords));
            if (gap < 0) return Double.MAX_VALUE;
            if (gap < nearGap) {
                near = other;
                nearWords = otherWords;
                nearGap = gap;
            }
        }
        if (!anyBody) {
            pieceWords = piece.words();
            for (Piece other : line.pieces()) {
                List<WordRow> otherWords = other.words();
                int gap = Math.max(left(otherWords), left(pieceWords)) - Math.min(right(otherWords), right(pieceWords));
                if (gap < 0) return Double.MAX_VALUE;
                if (gap < nearGap) {
                    near = other;
                    nearWords = otherWords;
                    nearGap = gap;
                }
            }
        }
        if (near == null) return Double.MAX_VALUE;
        boolean pieceIsRight = left(pieceWords) >= right(nearWords);
        WordRow end = pieceIsRight ? nearWords.get(nearWords.size() - 1) : nearWords.get(0);
        WordRow start = pieceIsRight ? pieceWords.get(0) : pieceWords.get(pieceWords.size() - 1);
        double x = pieceIsRight ? start.left() : start.right();
        double xEnd = pieceIsRight ? end.right() : end.left();
        double byLine = end.verticalCenter() + near.slope() * (x - xEnd);
        double byPiece = start.verticalCenter() + piece.slope() * (xEnd - x);
        double taller = Math.max(end.height(), start.height());
        double gap = Math.min(Math.abs(start.verticalCenter() - byLine), Math.abs(end.verticalCenter() - byPiece));
        return gap <= com.securedoc.platform.application.detection.ownlabel.PageRows.CENTRE_TOLERANCE * taller
                ? gap / taller : Double.MAX_VALUE;
    }

    /** Task 0237: the left edge of words in left-to-right order. */
    private static int left(List<WordRow> words) {
        return words.get(0).left();
    }

    /** Task 0237: the right edge of words. */
    private static int right(List<WordRow> words) {
        int right = 0;
        for (WordRow w : words) right = Math.max(right, w.right());
        return right;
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
                           double confidence, String text, boolean added) {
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

        /** Task 0237: the words, left to right. */
        List<WordRow> words() {
            return words;
        }

        /** Task 0237: the height of the tallest word. */
        int tallest() {
            int tallest = 0;
            for (WordRow w : words) tallest = Math.max(tallest, w.height());
            return tallest;
        }

        /**
         * Task 0237: the words that carry the row, left to right: all but small marks, a word under half the height of
         * {@code tallest} and no wider than it (a bar, a colon, a full stop read on their own). Empty: marks only.
         */
        List<WordRow> body(int tallest) {
            List<WordRow> body = new ArrayList<>();
            for (WordRow w : words) {
                if (w.height() * 2 >= tallest || w.width() > tallest) body.add(w);
            }
            return body;
        }

        /**
         * Whether the words stand one above the next, in the order read: each overlaps the one before across the page
         * and shares none of its height. Upright words of one line stand side by side, so they never do.
         */
        boolean stacked() {
            if (words.size() < 2) return false;
            for (int i = 1; i < words.size(); i++) {
                WordRow before = words.get(i - 1);
                WordRow word = words.get(i);
                boolean across = word.left() < before.right() && before.left() < word.right();
                boolean apart = word.top() >= before.bottom() || word.bottom() <= before.top();
                if (!across || !apart) return false;
            }
            return true;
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
    // ------------------------------------------------------------------------------------------------- task 0270

    /**
     * Task 0270 (owner 6 Dec 23:43, "Python reader only"; 7 Dec 07:13, the standard fallback removed): a page the Python
     * reading did not read fails as {@code READING_SERVICE_UNAVAILABLE} (never retried here); the case waits while the
     * service is down (ReadingOutage). No page is read the standard way instead. The client asks the service's health at
     * every page while it is down: cases wait during an outage, so few pages ask, and the client is back as soon as the
     * outage's own check finds the service (the outage proof round, 7 Dec 03:20: with 0263's 30 s, pages read in the
     * seconds after the outage ended were refused while the check said it worked).
     */
    public static final java.time.Duration RECHECK_WHILE_DOWN = java.time.Duration.ZERO;

    /** Task 0270: the Python reading did not read the page, and nothing reads it instead. */
    private static OcrProcessingException notRead(OcrPageInput input) {
        return onPage(input, TechnicalFailureCode.READING_SERVICE_UNAVAILABLE, false,
                "The reading service did not read the page", null);
    }
}
