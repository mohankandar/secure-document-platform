package com.securedoc.platform.infrastructure.review;

import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.port.out.ReviewPageRenderPort;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * PDFBox implementation that renders one source page to PNG for the reviewer workbench.
 * It never returns the full original document and never logs document content.
 * Confirmed-finding masks are applied only to the in-memory preview image; the source PDF is unchanged.
 */
@Component
public class PdfBoxReviewPageRenderAdapter implements ReviewPageRenderPort {

    private static final Logger log = LoggerFactory.getLogger(PdfBoxReviewPageRenderAdapter.class);
    private static final float PREVIEW_DPI = 144f;
    private static final int MASK_PADDING_PIXELS = 2;
    static final Duration DEFAULT_RENDER_TIMEOUT = Duration.ofSeconds(30);
    /** The renders of all previews; a render that never ends holds one of them, never a request thread. */
    private static final int RENDER_THREADS = 4;

    /**
     * P1-B scale must 1: PDFBox has no timeout, and a page built to make the renderer loop would hold the reviewer's
     * request for ever. The page is rendered on its own thread and given up after this long: the screen gets LV-PRC-006
     * ("Page couldn't be prepared", retry) and IT gets a log line.
     */
    private final Duration renderTimeout;
    private final ExecutorService renders = Executors.newFixedThreadPool(RENDER_THREADS, runnable -> {
        Thread thread = new Thread(runnable, "review-page-render");
        thread.setDaemon(true);
        return thread;
    });

    public PdfBoxReviewPageRenderAdapter() {
        this(DEFAULT_RENDER_TIMEOUT);
    }

    @Autowired
    public PdfBoxReviewPageRenderAdapter(
            @Value("${securedoc.review.preview-render-timeout:PT30S}") Duration renderTimeout) {
        if (renderTimeout == null || renderTimeout.isNegative() || renderTimeout.isZero()) {
            throw new IllegalArgumentException("securedoc.review.preview-render-timeout must be above zero");
        }
        this.renderTimeout = renderTimeout;
    }

    @Override
    public RenderedPage render(InputStream pdfContent, int pageNumber) {
        return render(pdfContent, pageNumber, List.of());
    }

    @Override
    public RenderedPage render(InputStream pdfContent, int pageNumber,
                               List<FindingLocation.BoundingBox> previewMasks) {
        if (pageNumber < 1) {
            throw new ValidationException(com.securedoc.platform.domain.error.LvErrorCode.REV_009, "Review page number must be at least 1");
        }
        List<FindingLocation.BoundingBox> safeMasks = previewMasks == null ? List.of() : List.copyOf(previewMasks);
        try (PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(pdfContent, "lexavault-review-")) {
            var document = staged.document();
            if (pageNumber > document.getNumberOfPages()) {
                throw new ValidationException(com.securedoc.platform.domain.error.LvErrorCode.REV_009, "Review page is outside the source document");
            }
            PDFRenderer renderer = new PDFRenderer(document);
            BufferedImage image = renderWithin(() -> renderer.renderImageWithDPI(pageNumber - 1, PREVIEW_DPI,
                    ImageType.RGB), pageNumber);
            try {
                applyPreviewMasks(image, safeMasks);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                if (!ImageIO.write(image, "png", output)) {
                    throw new IllegalStateException("PNG writer is unavailable");
                }
                if (!safeMasks.isEmpty()) {
                    log.info("REVIEW_PREVIEW_MASK_APPLIED page={} masks={} width={} height={}",
                            pageNumber, safeMasks.size(), image.getWidth(), image.getHeight());
                }
                return new RenderedPage(output.toByteArray(), "image/png", image.getWidth(), image.getHeight());
            } finally {
                image.flush();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to render review page preview", e);
        }
    }

    /** The render, given up after {@link #renderTimeout} (the abandoned thread ends when its document is closed). */
    BufferedImage renderWithin(java.util.concurrent.Callable<BufferedImage> render, int pageNumber) throws IOException {
        Future<BufferedImage> rendering = renders.submit(render);
        try {
            return rendering.get(renderTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException tooLong) {
            rendering.cancel(true);
            log.warn("REVIEW_PREVIEW_RENDER_TIMED_OUT page={} timeoutSeconds={} lvCode={}", pageNumber,
                    renderTimeout.toSeconds(), com.securedoc.platform.domain.error.LvErrorCode.PRC_006.code());
            throw new ReviewPageRenderTimedOutException();
        } catch (InterruptedException stopped) {
            rendering.cancel(true);
            Thread.currentThread().interrupt();
            throw new ReviewPageRenderTimedOutException();
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("Review page render failed", cause);
        }
    }

    /** The preview took longer than allowed: LV-PRC-006, worth a retry (503). */
    static final class ReviewPageRenderTimedOutException
            extends com.securedoc.platform.application.exception.TechnicalDependencyException {
        ReviewPageRenderTimedOutException() {
            super(com.securedoc.platform.application.exception.TechnicalDependency.PROCESSING,
                    com.securedoc.platform.application.exception.TechnicalFailureCode.UNKNOWN_TECHNICAL_FAILURE, true,
                    "Review page preview took too long", null, com.securedoc.platform.domain.error.LvErrorCode.PRC_006);
        }
    }

    private void applyPreviewMasks(BufferedImage image, List<FindingLocation.BoundingBox> previewMasks) {
        if (previewMasks.isEmpty()) return;
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.BLACK);
            for (FindingLocation.BoundingBox mask : previewMasks) {
                int left = Math.max(0, (int) Math.floor(mask.left() * image.getWidth()) - MASK_PADDING_PIXELS);
                int top = Math.max(0, (int) Math.floor(mask.top() * image.getHeight()) - MASK_PADDING_PIXELS);
                int right = Math.min(image.getWidth(),
                        (int) Math.ceil((mask.left() + mask.width()) * image.getWidth()) + MASK_PADDING_PIXELS);
                int bottom = Math.min(image.getHeight(),
                        (int) Math.ceil((mask.top() + mask.height()) * image.getHeight()) + MASK_PADDING_PIXELS);
                graphics.fillRect(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
            }
        } finally {
            graphics.dispose();
        }
    }
}
