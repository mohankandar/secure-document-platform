package com.securedoc.platform.infrastructure.extraction;

import com.securedoc.platform.application.debug.DebugTrace;
import com.securedoc.platform.application.debug.DebugTracePages;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.domain.vision.PageRoute;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.infrastructure.ocr.OcrProcessingException;
import com.securedoc.platform.infrastructure.ocr.TesseractOcrProperties;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Unit 17 normalization adapter for PDFs.
 *
 * <p>Each page prefers trusted embedded PDF text when it is meaningfully usable.
 * Sparse/image-only pages are rendered and sent through the provider-neutral OCR
 * port. Native and OCR pages are normalized into the same {@link PageText}/{@link TextSpan}
 * representation, so the approved Unit 16 AI-first pipeline remains unchanged.
 */
@Component
@Primary
public class HybridPdfTextExtractionAdapter implements TextExtractionPort {

    private static final String PDF_MIME_TYPE = "application/pdf";

    private final PdfBoxTextExtractionAdapter nativeExtractor;
    private final OcrPort ocrPort;
    private final TesseractOcrProperties properties;
    /** Task 0358: made when the sideways-text trial first reads a page. */
    private volatile com.securedoc.platform.infrastructure.redaction.TesseractTurnedLines turnedLines;

    public HybridPdfTextExtractionAdapter(PdfBoxTextExtractionAdapter nativeExtractor,
                                          OcrPort ocrPort,
                                          TesseractOcrProperties properties) {
        this.nativeExtractor = Objects.requireNonNull(nativeExtractor);
        this.ocrPort = Objects.requireNonNull(ocrPort);
        this.properties = Objects.requireNonNull(properties);
    }

    /**
     * Task 0358: the sideways-text trial ({@code securedoc.detection.sideways-text.enabled}, off by default), set where
     * pages are read, so the extraction step and Find's re-reading of page places read the same text.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void sidewaysText(@org.springframework.beans.factory.annotation.Value(
            com.securedoc.platform.application.settings.DetectionSettings.SIDEWAYS_TEXT_VALUE) boolean enabled) {
        SidewaysText.enabled(enabled);
    }

    @Override
    public TextExtractionOutput extract(InputStream content, String mimeType) {
        return extract(content, mimeType, null, null, false).text();
    }

    /**
     * Task 0047: only the given pages, so the redaction step's final check does not OCR pages without findings again.
     * Each page goes through the same steps as in {@link #extract(InputStream, String)} (native text, the sparse-page
     * image check, OCR), so its text and offsets are the ones detection used.
     */
    @Override
    public TextExtractionOutput extractPages(InputStream content, String mimeType, Set<Integer> pageNumbers) {
        return extract(content, mimeType, Set.copyOf(pageNumbers), null, false).text();
    }

    @Override
    public RoutedOutput extractRouted(InputStream content, String mimeType, Set<Integer> pageNumbers,
                                      double ocrThreshold) {
        return extract(content, mimeType, pageNumbers == null ? null : Set.copyOf(pageNumbers), ocrThreshold, true);
    }

    @Override
    public TextExtractionOutput extractReadable(InputStream content, String mimeType, Set<Integer> pageNumbers) {
        return extract(content, mimeType, pageNumbers == null ? null : Set.copyOf(pageNumbers), null, true).text();
    }

    /** Task 0209: as {@link #extractReadable}, for our own finished file: its invisible layer is our own reading. */
    @Override
    public TextExtractionOutput extractFinished(InputStream content, String mimeType, Set<Integer> pageNumbers) {
        return extract(content, mimeType, pageNumbers == null ? null : Set.copyOf(pageNumbers), null, true, false, true)
                .text();
    }

    /**
     * Task 0194: as {@link #extractReadable}, and every page is read by OCR, even one that carries a text layer. For the
     * final check's second reading of a picture page: the finished page's searchable layer is the burn step's own OCR of
     * the redacted image (it lost a whole row on v6d-16), so reading it again is no second reading.
     */
    @Override
    public TextExtractionOutput extractByOcr(InputStream content, String mimeType, Set<Integer> pageNumbers) {
        return extract(content, mimeType, pageNumbers == null ? null : Set.copyOf(pageNumbers), null, true, true).text();
    }

    /** Task 0119: the stored text of every page with its form fields; no OCR. */
    @Override
    public TextExtractionOutput extractTextLayer(InputStream content, String mimeType) {
        if (!PDF_MIME_TYPE.equals(mimeType)) return nativeExtractor.extract(content, mimeType);
        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTextExtractionAdapter.stageForProcessing(content,
                "lexavault-text-layer-")) {
            PDDocument document = staged.document();
            PdfBoxTextExtractionAdapter.refuseUnreadableForm(document);
            TextExtractionOutput stored = nativeExtractor.extractDocument(document);
            List<PageText> pages = new ArrayList<>(stored.pages().size());
            long characters = 0;
            for (PageText page : stored.pages()) {
                PageText withFields = PdfFormFieldText.with(document, document.getPage(page.pageNumber() - 1), page);
                pages.add(withFields);
                characters += withFields.text().length();
            }
            return new TextExtractionOutput(pages, characters, stored.hasEmbeddedText(), false);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read the PDF's text", e);
        }
    }

    /**
     * @param onlyPages      null: every page
     * @param routeThreshold task 0064: null routes no page
     * @param lenient        task 0064: a page OCR cannot read (no text, or too poor) fails nothing: it is kept with what
     *                       was read. Every other failure (OCR missing, timed out, ...) stops the document as before.
     */
    private RoutedOutput extract(InputStream content, String mimeType, Set<Integer> onlyPages, Double routeThreshold,
                                 boolean lenient) {
        return extract(content, mimeType, onlyPages, routeThreshold, lenient, false);
    }

    /** As above; {@code byOcr} (task 0194): a page's text layer never stands in for OCR. */
    private RoutedOutput extract(InputStream content, String mimeType, Set<Integer> onlyPages, Double routeThreshold,
                                 boolean lenient, boolean byOcr) {
        return extract(content, mimeType, onlyPages, routeThreshold, lenient, byOcr, false);
    }

    /**
     * As above; {@code ourLayer} (task 0209): the file is our own finished file, whose invisible layer over a picture is
     * our own reading of the redacted page, so it stands for the page as before. Otherwise such a page (a sender's
     * scan with its own searchable layer, {@link ScanTextLayer}) is read by our OCR.
     */
    private RoutedOutput extract(InputStream content, String mimeType, Set<Integer> onlyPages, Double routeThreshold,
                                 boolean lenient, boolean byOcr, boolean ourLayer) {
        if (!PDF_MIME_TYPE.equals(mimeType)) {
            return new RoutedOutput(onlyPages == null ? nativeExtractor.extract(content, mimeType)
                    : nativeExtractor.extractPages(content, mimeType, onlyPages), List.of());
        }

        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTextExtractionAdapter.stageForProcessing(content, "lexavault-hybrid-text-")) {
            PDDocument document = staged.document();
            PdfBoxTextExtractionAdapter.refuseUnreadableForm(document);
            TextExtractionOutput nativeOutput = onlyPages == null ? nativeExtractor.extractDocument(document) : null;
            PDFRenderer renderer = new PDFRenderer(document);
            List<PageText> normalizedPages = new ArrayList<>(document.getNumberOfPages());
            boolean hasEmbeddedText = false;
            boolean usedOcr = false;
            long totalChars = 0;
            PageRouter router = routeThreshold == null ? null : new PageRouter(ocrPort, properties);
            List<PageRoute> routes = new ArrayList<>();

            for (int index = 0; index < document.getNumberOfPages(); index++) {
                int pageNumber = index + 1;
                if (onlyPages != null && !onlyPages.contains(pageNumber)) continue;
                PageText nativePage = nativeOutput != null
                        ? nativePage(nativeOutput.pages(), pageNumber)
                        : nativeExtractor.extractPage(document, pageNumber);

                if (nativePage != null && !nativePage.text().isBlank()) {
                    hasEmbeddedText = true;
                }

                // Task 0209: a sender's scan with its own searchable layer is read by our OCR.
                boolean sendersScan = !byOcr && !ourLayer && hasMeaningfulNativeText(nativePage)
                        && ScanTextLayer.onlyInvisibleOverPicture(document.getPage(index));
                if (!byOcr && !sendersScan && hasMeaningfulNativeText(nativePage)
                        && !shouldOcrSparseNativePage(renderer, index, nativePage)) {
                    // Task 0053: with the form fields; whether the page needs OCR was decided by its own text.
                    PageText withFields = sideways(document, pageNumber,
                            PdfFormFieldText.with(document, document.getPage(index), nativePage), byOcr || ourLayer);
                    normalizedPages.add(withFields);
                    totalChars += withFields.text().length();
                    if (DebugTrace.on()) traceTextPage(renderer, index, withFields);
                    if (router != null) routes.add(traced(router.route(document, renderer, index, null, true, routeThreshold)));
                    continue;
                }

                Recognized ocrPage;
                try {
                    ocrPage = recognizePage(document.getPage(index), renderer, index, pageNumber, lenient);
                } catch (TechnicalDependencyException failure) {
                    // Task 0039: the failure carries the page number (only the number) up to Support. The code,
                    // retry and outcome are unchanged.
                    throw failure.page() != null ? failure : failure.withPage(pageNumber);
                }
                // Task 0099: with the page's own text that OCR did not see (white, tiny, covered). Task 0208: never for
                // the final check's second reading by OCR: a finished file's own text is the burn step's searchable
                // layer, lying on top of the OCR words (each row read twice, so a label of several words was no longer
                // found); the final check searches that text on its own (extractTextLayer, with its form fields).
                // Task 0209: on a sender's scan, its layer only where OCR read nothing (one reading per place).
                PageText withFields = byOcr ? ocrPage.page() : PdfFormFieldText.with(document, document.getPage(index),
                        sendersScan ? HiddenNativeText.onlyWhereOcrReadNothing(ocrPage.page(), nativePage)
                                : HiddenNativeText.with(ocrPage.page(), nativePage));
                withFields = sideways(document, pageNumber, withFields, byOcr || ourLayer);
                normalizedPages.add(withFields);
                totalChars += withFields.text().length();
                usedOcr = true;
                DebugTracePages.read("reading.ocr", withFields, nativePage);
                if (router != null) {
                    routes.add(traced(router.route(document, renderer, index, ocrPage.output(), ocrPage.readable(),
                            routeThreshold)));
                }
            }

            return new RoutedOutput(new TextExtractionOutput(normalizedPages, totalChars, hasEmbeddedText, usedOcr),
                    routes);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to normalize PDF text", e);
        }
    }

    /**
     * Task 0358 (trial, off by default): the page with its turned lines (a note printed sideways in a margin) added after
     * its text ({@link SidewaysText}). Never for the final check's own readings ({@code checkReading}: our finished
     * file, or the second reading by OCR). A page whose turned lines cannot be read keeps its text as it was.
     */
    private PageText sideways(PDDocument document, int pageNumber, PageText page, boolean checkReading) {
        if (!SidewaysText.on() || checkReading) return page;
        long started = System.nanoTime();
        java.util.List<java.util.List<com.securedoc.platform.application.port.out.TurnedLinesPort.Word>> lines =
                turnedLines().turnedLines(document, pageNumber);
        PageText with = SidewaysText.with(page, lines);
        org.slf4j.LoggerFactory.getLogger(HybridPdfTextExtractionAdapter.class).info(
                "SIDEWAYS_READ page={} lines={} added={} durationMs={}", pageNumber, lines.size(),
                SidewaysText.added(page, with), (System.nanoTime() - started) / 1_000_000);
        return with;
    }

    private com.securedoc.platform.infrastructure.redaction.TesseractTurnedLines turnedLines() {
        if (turnedLines == null) {
            turnedLines = new com.securedoc.platform.infrastructure.redaction.TesseractTurnedLines(properties);
        }
        return turnedLines;
    }

    /** Task 0181: a page read from its own text, in the debug trace: its picture and its words. */
    private void traceTextPage(PDFRenderer renderer, int index, PageText page) {
        try {
            BufferedImage image = renderer.renderImageWithDPI(index, Math.max(72, properties.getRenderDpi()) / 2f,
                    ImageType.RGB);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            if (ImageIO.write(image, "png", png)) DebugTrace.image(page.pageNumber(), "routed", png.toByteArray());
            image.flush();
        } catch (IOException | RuntimeException notDrawn) {
            // The trace is for development; a picture it can't draw changes nothing.
        }
        DebugTracePages.read("reading.textLayer", page, null);
    }

    /** Task 0181: the page's route, in the debug trace. */
    private static PageRoute traced(PageRoute route) {
        DebugTrace.record(route.page(), "route", DebugTrace.data(
                "path", route.path().name(), "reasons", route.reasons().stream().map(Enum::name).toList(),
                "ocrConfidence", route.ocrConfidence(), "signatures", route.signatures().size()));
        return route;
    }

    /** A word read with at least this confidence counts as read by the straight reading. */
    private static final double READ_CONFIDENCE = 0.70;

    /** The letters and digits of the words a straight reading of {@code area} reads with confidence. */
    private int lettersRead(BufferedImage area, int pageNumber) {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(area, "png", png)) throw new IllegalStateException("not written");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        OcrPort.OcrPageOutput read = ocrPort.readBlock(new OcrPort.OcrPageInput(pageNumber, png.toByteArray(),
                "image/png", area.getWidth(), area.getHeight()));
        int letters = 0;
        for (OcrPort.OcrTextSpan word : read.spans()) {
            if (word.confidence() < READ_CONFIDENCE) continue;
            for (int i = word.startOffset(); i < word.endOffset() && i < read.text().length(); i++) {
                if (Character.isLetterOrDigit(read.text().charAt(i))) letters++;
            }
        }
        return letters;
    }

    /** @param readable false only when lenient: OCR could not read the page (no text, or too poor) */
    private record Recognized(PageText page, OcrPort.OcrPageOutput output, boolean readable) { }

    private Recognized recognizePage(PDPage page, PDFRenderer renderer,
                                     int pageIndex, int pageNumber, boolean lenient) throws IOException {
        int dpi = Math.max(72, properties.getRenderDpi());
        BufferedImage image = renderer.renderImageWithDPI(pageIndex, dpi, ImageType.RGB);
        try {
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", png)) {
                throw new OcrProcessingException(TechnicalFailureCode.OCR_PROCESS_FAILED, false, "Unable to render PDF page for OCR", com.securedoc.platform.domain.error.LvErrorCode.PRC_006);
            }

            if (DebugTrace.on()) DebugTrace.image(pageNumber, "routed", png.toByteArray());
            // Task 0177: a page with a picture (an ID card's photo, PageRouter's picture test) is read a second time as
            // sparse text, for the small field codes and labels beside the photo that a page-layout reading leaves out.
            OcrPort.OcrPageInput ocrInput = new OcrPort.OcrPageInput(
                    pageNumber, png.toByteArray(), "image/png", image.getWidth(), image.getHeight());
            boolean picture = !PageRouter.pictureRegions(renderer.renderImageWithDPI(pageIndex, PageRouter.PICTURE_DPI,
                    ImageType.RGB)).isEmpty();
            OcrPort.OcrPageOutput output = picture ? ocrPort.recognizeWithSparseText(ocrInput)
                    : ocrPort.recognize(ocrInput);

            boolean visuallyBlank = isVisuallyBlank(image);
            boolean noText = output.text().isBlank() && !visuallyBlank;
            boolean tooPoor = !output.text().isBlank()
                    && output.confidence() < clamp01(properties.getMinimumPageConfidence());
            if (noText && !lenient) {
                throw new OcrProcessingException(
                        TechnicalFailureCode.OCR_PROCESS_FAILED, false,
                        "OCR produced no readable text for a non-blank page", com.securedoc.platform.domain.error.LvErrorCode.PRC_002);
            }
            if (tooPoor && !lenient) {
                throw new OcrProcessingException(
                        TechnicalFailureCode.OCR_PROCESS_FAILED, false,
                        "OCR confidence is below the configured minimum", com.securedoc.platform.domain.error.LvErrorCode.PRC_003);
            }

            PDRectangle mediaBox = page.getMediaBox();
            int pageWidth = Math.round(mediaBox.getWidth());
            int pageHeight = Math.round(mediaBox.getHeight());
            List<TextSpan> spans = output.spans().stream()
                    .map(span -> new TextSpan(
                            span.startOffset(), span.endOffset(),
                            span.left(), span.top(), span.width(), span.height(), span.confidence()))
                    .toList();

            List<VisualRegion> visualRegions = new ArrayList<>(SolidDarkRectangleDetector.detect(image));
            FieldInk.Check ink = FieldInk.check(renderer.renderImageWithDPI(pageIndex, PageRouter.INK_DPI,
                    ImageType.GRAY), output);
            visualRegions.addAll(ink.regions());
            // The ink the letter share was weighed on, so a replay shows how many pages fall under the floor.
            DebugTrace.record(pageNumber, "inkCheck.letterInk", DebugTrace.data("pixels", ink.letterInk(),
                    "weighed", ink.unreadLetterShare() != null));
            if (com.securedoc.platform.application.detection.service.SlantedPages.on()) {
                visualRegions.addAll(SlantedText.regions(image, dpi, area -> lettersRead(area, pageNumber)));
            }
            return new Recognized(new PageText(pageNumber, pageWidth, pageHeight,
                    output.text(), spans, visualRegions, ExtractionSource.OCR, output.confidence(), output.reader(),
                    ink.unreadLetterShare()), output,
                    !noText && !tooPoor);
        } finally {
            image.flush();
        }
    }

    private boolean hasMeaningfulNativeText(PageText page) {
        if (page == null || page.text().isBlank() || page.spans().isEmpty()) {
            return false;
        }
        long nonWhitespace = page.text().codePoints().filter(cp -> !Character.isWhitespace(cp)).count();
        return nonWhitespace >= Math.max(1, properties.getMinNativeCharacters());
    }

    /**
     * Detects the mixed-page case where a PDF has enough embedded text to pass the normal native
     * threshold (for example a title/footer) but the meaningful customer data is actually inside
     * a large raster image. We inspect only sparse native pages and only at low DPI, keeping the
     * common fully-digital path fast while preventing scanned appendices from bypassing OCR.
     */
    private boolean shouldOcrSparseNativePage(PDFRenderer renderer,
                                              int pageIndex,
                                              PageText nativePage) throws IOException {
        long nonWhitespace = nativePage.text().codePoints()
                .filter(cp -> !Character.isWhitespace(cp))
                .count();
        int maxCharacters = Math.max(
                properties.getMinNativeCharacters(),
                properties.getSparseNativeImageCheckMaxCharacters());
        if (nonWhitespace > maxCharacters) {
            return false;
        }

        int inspectionDpi = Math.max(36, properties.getSparseNativeImageCheckDpi());
        BufferedImage preview = renderer.renderImageWithDPI(pageIndex, inspectionDpi, ImageType.GRAY);
        try {
            double darkRatio = darkPixelRatio(preview);
            return darkRatio >= clamp01(properties.getSparseNativeImageDarkPixelRatio());
        } finally {
            preview.flush();
        }
    }

    /**
     * Fail closed for non-blank image pages that OCR cannot read, while allowing
     * genuinely blank pages to continue through the no-finding safe-output path.
     */
    private boolean isVisuallyBlank(BufferedImage image) {
        return darkPixelRatio(image) <= Math.max(0.0, properties.getBlankPageDarkPixelRatio());
    }

    static double darkPixelRatio(BufferedImage image) {
        long sampled = 0;
        long dark = 0;
        int step = Math.max(1, Math.min(image.getWidth(), image.getHeight()) / 500);
        for (int y = 0; y < image.getHeight(); y += step) {
            for (int x = 0; x < image.getWidth(); x += step) {
                int rgb = image.getRGB(x, y);
                int red = (rgb >> 16) & 0xff;
                int green = (rgb >> 8) & 0xff;
                int blue = rgb & 0xff;
                int luminance = (red * 2126 + green * 7152 + blue * 722) / 10000;
                if (luminance < 245) {
                    dark++;
                }
                sampled++;
            }
        }
        if (sampled == 0) {
            return 0.0;
        }
        return (double) dark / sampled;
    }

    private static double clamp01(double value) {
        if (value < 0.0) return 0.0;
        if (value > 1.0) return 1.0;
        return value;
    }

    private static PageText nativePage(List<PageText> pages, int pageNumber) {
        if (pages == null || pageNumber < 1 || pageNumber > pages.size()) {
            return null;
        }
        PageText candidate = pages.get(pageNumber - 1);
        return candidate.pageNumber() == pageNumber
                ? candidate
                : pages.stream().filter(page -> page.pageNumber() == pageNumber).findFirst().orElse(null);
    }
}
