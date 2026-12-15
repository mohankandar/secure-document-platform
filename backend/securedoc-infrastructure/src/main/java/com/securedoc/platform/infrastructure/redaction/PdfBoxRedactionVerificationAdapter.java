package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.exception.TechnicalFailureCode;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.RedactionVerificationPort;
import com.securedoc.platform.application.port.out.RedactionVerificationPort.RedactedValues;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Security verification for the selective V1 redaction artifact.
 *
 * <p>Untouched static pages may retain native searchable text. Every page containing an expected
 * redaction target, however, must be burn-flattened with no extractable text layer. No active
 * annotations may remain anywhere in the finished artifact. Each expected target must also be
 * visually covered by an opaque dark region. Page count is checked against independently recorded
 * source extraction metadata.
 */
@Component
public class PdfBoxRedactionVerificationAdapter implements RedactionVerificationPort {

    private static final float VERIFY_DPI = 96f;
    private static final int DARK_CHANNEL_THRESHOLD = 45;
    private static final double REQUIRED_DARK_RATIO = 0.90;
    private static final double REQUIRED_DARK_RATIO_WITH_DIGITS = 0.40;
    private static final double INTERIOR_MARGIN_RATIO = 0.15;

    /** Task 0300: turned text in the output is read as words too (switch securedoc.reading.turned-text.enabled). */
    private boolean turnedText = true;

    @org.springframework.beans.factory.annotation.Value(com.securedoc.platform.application.settings.DetectionSettings.TURNED_TEXT_VALUE)
    void setTurnedText(boolean enabled) {
        this.turnedText = enabled;
    }

    /** Task 0300: the same check with turned text read as words, or not. */
    public PdfBoxRedactionVerificationAdapter withTurnedText(boolean enabled) {
        this.turnedText = enabled;
        return this;
    }

    @Override
    public VerificationResult verify(InputStream pdfContent,
                                     int expectedSourcePageCount,
                                     List<RedactionTarget> expectedTargets) {
        return verify(pdfContent, expectedSourcePageCount, expectedTargets, false, RedactedValues.none());
    }

    /**
     * Task 0044. Image-only output (searchable off): redacted pages must have no extractable text, as before. Searchable
     * output: redacted pages hold the OCR layer. In both: the text of every output page (original text on untouched
     * pages, the layer on redacted ones) must not contain any redacted value. Compared in memory; nothing is kept.
     */
    @Override
    public VerificationResult verify(InputStream pdfContent,
                                     int expectedSourcePageCount,
                                     List<RedactionTarget> expectedTargets,
                                     boolean searchableText,
                                     RedactedValues redactedValues) {
        RedactedValues values = redactedValues == null ? RedactedValues.none() : redactedValues;
        List<RedactionTarget> targets = expectedTargets == null ? List.of() : List.copyOf(expectedTargets);
        if (pdfContent == null) {
            return VerificationResult.failed(0, targets.size(), 0, false,
                    TechnicalFailureCode.REDACTION_OUTPUT_EMPTY, "Generated PDF is empty");
        }
        if (expectedSourcePageCount < 1) {
            return VerificationResult.failed(0, targets.size(), 0, false,
                    TechnicalFailureCode.REDACTION_SOURCE_PAGES_UNKNOWN,
                    "Source page count is unavailable for verification");
        }

        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(pdfContent, "lexavault-redaction-verify-")) {
            PDDocument document = staged.document();
            int pageCount = document.getNumberOfPages();
            if (pageCount != expectedSourcePageCount) {
                return VerificationResult.failed(pageCount, targets.size(), 0, false,
                        TechnicalFailureCode.REDACTION_PAGE_COUNT_MISMATCH,
                        "Generated PDF page count does not match source");
            }

            Set<Integer> redactedPages = targetPages(targets);
            if (!searchableText && hasExtractableTextOnPages(document, redactedPages)) {
                return VerificationResult.failed(pageCount, targets.size(), 0, true,
                        TechnicalFailureCode.REDACTION_TEXT_LAYER_REMAINS,
                        "A redacted page still contains an extractable text layer");
            }
            if (hasAnyAnnotations(document)) {
                return VerificationResult.failed(pageCount, targets.size(), 0, false,
                        TechnicalFailureCode.REDACTION_ANNOTATIONS_REMAIN,
                        "Generated PDF still contains annotations");
            }

            int covered = verifyTargetCoverage(document, targets);
            if (covered != targets.size()) {
                return VerificationResult.failed(pageCount, targets.size(), covered, false,
                        TechnicalFailureCode.REDACTION_REGION_NOT_COVERED,
                        "One or more expected redaction regions are not visually covered");
            }

            String inText = redactedValueInText(document, values);
            if (inText != null) {
                return VerificationResult.valueFound(pageCount, targets.size(), covered,
                        "A redacted value appears in the output text", inText);
            }

            // Task 0050: the whole file, not only the text of its pages.
            PdfWholeFileCheck.Outcome whole = PdfWholeFileCheck.check(document, values);
            switch (whole.result()) {
                case REDACTED_VALUE -> {
                    return VerificationResult.valueFound(pageCount, targets.size(), covered,
                            "A redacted value appears in the output file", found(whole.found(), null, "FILE"));
                }
                case HIDDEN_CONTENT -> {
                    return VerificationResult.failed(pageCount, targets.size(), covered, false,
                            TechnicalFailureCode.REDACTION_HIDDEN_CONTENT_REMAINS,
                            "Generated PDF still contains hidden or active content");
                }
                case CLEAN -> { }
            }

            return VerificationResult.safe(pageCount, targets.size(), covered);
        } catch (IOException | RuntimeException e) {
            return VerificationResult.failed(0, targets.size(), 0, false,
                    TechnicalFailureCode.REDACTION_OUTPUT_UNPARSABLE,
                    "Generated PDF could not be parsed for verification");
        }
    }

    private Set<Integer> targetPages(List<RedactionTarget> targets) {
        Set<Integer> pages = new LinkedHashSet<>();
        for (RedactionTarget target : targets) pages.add(target.pageNumber());
        return pages;
    }

    private boolean hasExtractableTextOnPages(PDDocument document, Set<Integer> pageNumbers) throws IOException {
        for (int pageNumber : pageNumbers) {
            if (pageNumber < 1 || pageNumber > document.getNumberOfPages()) return true;
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(pageNumber);
            stripper.setEndPage(pageNumber);
            String extracted = stripper.getText(document);
            if (extracted != null && !extracted.isBlank()) return true;
        }
        return false;
    }

    /** Page by page, so the text of at most one page is held at a time; the text is never kept or logged. */
    /**
     * Task 0165 (LV-RED-005 names what it found): null when no redacted value is in any page's text; otherwise which
     * value (its label: kind and page it was covered on), how it matched, and the output page. Codes only.
     */
    private String redactedValueInText(PDDocument document, RedactedValues values) throws IOException {
        if (values.isEmpty()) return null;
        PDFTextStripper stripper = new PDFTextStripper();
        for (int pageNumber = 1; pageNumber <= document.getNumberOfPages(); pageNumber++) {
            stripper.setStartPage(pageNumber);
            stripper.setEndPage(pageNumber);
            String text = stripper.getText(document);
            if (turnedText) {
                // Task 0300: a turned copy of a covered value is found as words too, so it stops the document.
                text = text + "\n" + com.securedoc.platform.infrastructure.extraction.TurnedText.textOf(document, pageNumber);
            }
            RedactedValues.Found found = values.find(text);
            if (found != null) return found(found, pageNumber, "PAGE_TEXT");
        }
        return null;
    }

    private static String found(RedactedValues.Found found, Integer outputPage, String in) {
        return "value=" + (found == null || found.label() == null ? "UNNAMED" : found.label())
                + " form=" + (found == null ? "UNKNOWN" : found.form())
                + (outputPage == null ? "" : " outputPage=" + outputPage) + " in=" + in;
    }

    private boolean hasAnyAnnotations(PDDocument document) throws IOException {
        for (int pageIndex = 0; pageIndex < document.getNumberOfPages(); pageIndex++) {
            if (!document.getPage(pageIndex).getAnnotations().isEmpty()) return true;
        }
        return false;
    }

    /** Render one target page at a time so verification memory is page-bounded. */
    private int verifyTargetCoverage(PDDocument document, List<RedactionTarget> targets) throws IOException {
        if (targets.isEmpty()) return 0;

        Map<Integer, List<RedactionTarget>> targetsByPage = new LinkedHashMap<>();
        for (RedactionTarget target : targets) {
            targetsByPage.computeIfAbsent(target.pageNumber(), ignored -> new java.util.ArrayList<>()).add(target);
        }

        PDFRenderer renderer = new PDFRenderer(document);
        int covered = 0;
        for (Map.Entry<Integer, List<RedactionTarget>> entry : targetsByPage.entrySet()) {
            int pageIndex = entry.getKey() - 1;
            if (pageIndex < 0 || pageIndex >= document.getNumberOfPages()) continue;
            BufferedImage image = renderer.renderImageWithDPI(pageIndex, VERIFY_DPI);
            try {
                for (RedactionTarget target : entry.getValue()) {
                    // Task 0062: around kept digits the cover is still mostly dark; the page's own text would not be.
                    if (isRegionDark(image, target.solidPart(), REQUIRED_DARK_RATIO)
                            && (target.kept() == null
                                    || isRegionDark(image, target.keptPart(), REQUIRED_DARK_RATIO_WITH_DIGITS))) {
                        covered++;
                    }
                }
            } finally {
                image.flush();
            }
        }
        return covered;
    }

    /**
     * T37: a turned cover is dark inside its own shape, shrunk towards its centre by the interior margin on each side;
     * the corners of the upright box around it are the page's own and are not sampled.
     */
    private boolean isTurnedRegionDark(BufferedImage image, RedactionTarget target, double requiredRatio) {
        int imageWidth = image.getWidth();
        int imageHeight = image.getHeight();
        com.securedoc.platform.application.port.out.PdfRedactionPort.Quad q = target.turned();
        double[] xs = q.xs(), ys = q.ys();
        double cx = (xs[0] + xs[1] + xs[2] + xs[3]) / 4, cy = (ys[0] + ys[1] + ys[2] + ys[3]) / 4;
        double keep = 1.0 - 2 * INTERIOR_MARGIN_RATIO;
        com.securedoc.platform.application.port.out.PdfRedactionPort.Quad inner =
                new com.securedoc.platform.application.port.out.PdfRedactionPort.Quad(
                        cx + (xs[0] - cx) * keep, cy + (ys[0] - cy) * keep, cx + (xs[1] - cx) * keep,
                        cy + (ys[1] - cy) * keep, cx + (xs[2] - cx) * keep, cy + (ys[2] - cy) * keep,
                        cx + (xs[3] - cx) * keep, cy + (ys[3] - cy) * keep);
        int x0 = clamp((int) Math.floor(inner.minX() * imageWidth), 0, imageWidth - 1);
        int y0 = clamp((int) Math.floor(inner.minY() * imageHeight), 0, imageHeight - 1);
        int x1 = clamp((int) Math.ceil(inner.maxX() * imageWidth), x0 + 1, imageWidth);
        int y1 = clamp((int) Math.ceil(inner.maxY() * imageHeight), y0 + 1, imageHeight);
        long sampled = 0;
        long dark = 0;
        int stepX = Math.max(1, (x1 - x0) / 80);
        int stepY = Math.max(1, (y1 - y0) / 40);
        for (int y = y0; y < y1; y += stepY) {
            for (int x = x0; x < x1; x += stepX) {
                if (!inner.contains((x + 0.5) / imageWidth, (y + 0.5) / imageHeight)) continue;
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                sampled++;
                if (r <= DARK_CHANNEL_THRESHOLD && g <= DARK_CHANNEL_THRESHOLD && b <= DARK_CHANNEL_THRESHOLD) dark++;
            }
        }
        return sampled > 0 && ((double) dark / sampled) >= requiredRatio;
    }

    private boolean isRegionDark(BufferedImage image, RedactionTarget target, double requiredRatio) {
        if (target.isTurned()) return isTurnedRegionDark(image, target, requiredRatio);
        int imageWidth = image.getWidth();
        int imageHeight = image.getHeight();

        double left = target.left();
        double top = target.top();
        double width = target.width();
        double height = target.height();

        double marginX = width * INTERIOR_MARGIN_RATIO;
        double marginY = height * INTERIOR_MARGIN_RATIO;
        double sampleLeft = left + marginX;
        double sampleTop = top + marginY;
        double sampleWidth = Math.max(width - (2 * marginX), width * 0.50);
        double sampleHeight = Math.max(height - (2 * marginY), height * 0.50);

        int x0 = clamp((int) Math.floor(sampleLeft * imageWidth), 0, imageWidth - 1);
        int y0 = clamp((int) Math.floor(sampleTop * imageHeight), 0, imageHeight - 1);
        int x1 = clamp((int) Math.ceil((sampleLeft + sampleWidth) * imageWidth), x0 + 1, imageWidth);
        int y1 = clamp((int) Math.ceil((sampleTop + sampleHeight) * imageHeight), y0 + 1, imageHeight);

        long sampled = 0;
        long dark = 0;
        int stepX = Math.max(1, (x1 - x0) / 40);
        int stepY = Math.max(1, (y1 - y0) / 20);
        for (int y = y0; y < y1; y += stepY) {
            for (int x = x0; x < x1; x += stepX) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                sampled++;
                if (r <= DARK_CHANNEL_THRESHOLD && g <= DARK_CHANNEL_THRESHOLD && b <= DARK_CHANNEL_THRESHOLD) dark++;
            }
        }
        return sampled > 0 && ((double) dark / sampled) >= requiredRatio;
    }

    private int clamp(int value, int min, int max) {
        if (max < min) return min;
        return Math.max(min, Math.min(max, value));
    }
}
