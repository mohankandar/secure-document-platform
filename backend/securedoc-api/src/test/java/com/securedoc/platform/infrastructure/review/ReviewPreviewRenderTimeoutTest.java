package com.securedoc.platform.infrastructure.review;

import com.securedoc.platform.application.error.LvErrorCodes;
import com.securedoc.platform.application.exception.TechnicalDependencyException;
import com.securedoc.platform.domain.error.LvErrorCode;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * P1-B scale must 1: PDFBox has no timeout, so a page that makes the renderer loop held the reviewer's request for
 * ever. The preview is now given up after the render timeout: LV-PRC-006, retryable (503), and the request is free.
 */
class ReviewPreviewRenderTimeoutTest {

    @Test
    void aRenderThatDoesNotEndIsGivenUpWithPrc006() {
        PdfBoxReviewPageRenderAdapter adapter = new PdfBoxReviewPageRenderAdapter(Duration.ofMillis(300));
        long t0 = System.nanoTime();

        TechnicalDependencyException refused = assertThrows(TechnicalDependencyException.class,
                () -> adapter.renderWithin(() -> {
                    Thread.sleep(20_000); // a render that loops
                    return null;
                }, 1));

        long tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
        assertTrue(tookMs < 5_000, "given up at the timeout: " + tookMs + " ms");
        assertEquals(LvErrorCode.PRC_006, LvErrorCodes.of(refused));
        assertTrue(refused.retryable(), "worth a retry");
    }

    @Test
    void aRenderInTimeIsReturnedAndItsOwnFailureIsKept() throws Exception {
        PdfBoxReviewPageRenderAdapter adapter = new PdfBoxReviewPageRenderAdapter(Duration.ofSeconds(5));
        BufferedImage page = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        assertSame(page, adapter.renderWithin(() -> page, 1));
        assertThrows(java.io.IOException.class, () -> adapter.renderWithin(() -> {
            throw new java.io.IOException("broken page");
        }, 1));
    }

    @Test
    void aTimeoutOfZeroIsRefusedAtStart() {
        assertThrows(IllegalArgumentException.class, () -> new PdfBoxReviewPageRenderAdapter(Duration.ZERO));
        assertEquals(Duration.ofSeconds(30), PdfBoxReviewPageRenderAdapter.DEFAULT_RENDER_TIMEOUT);
    }
}
