package com.securedoc.platform.infrastructure.redaction;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.port.out.OcrPort;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOptions;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0155: twelve redactions of six v6 documents (three typed, three scanned) at the same time, the way the REDACT
 * stage runs them, with the text layer and the test mark on (each redacted page then has three content streams and
 * more than 16 KB of drawing). Every result is opened: as many pages as the source, every page renders, every
 * redaction box is black, and PDFBox logs neither "overwriting the existing file" nor "read() returns -1".
 */
class ParallelRedactionV6Test {

    private static final List<String> SAMPLES = List.of(
            "typed-1-ts-purchase.pdf", "typed-2-closing-disclosure.pdf", "typed-3-deed-of-trust.pdf",
            "scanned-1-photo-id.pdf", "scanned-2-photo-id.pdf", "scanned-3-ts-upgrade.pdf");
    private static final int ROUNDS = 2;
    private static final float CHECK_DPI = 50f;

    private final List<Logger> watched = new ArrayList<>();
    private final ListAppender<ILoggingEvent> pdfboxLog = new ListAppender<>();

    @BeforeEach
    void watchPdfbox() {
        pdfboxLog.start();
        for (String name : List.of("org.apache.pdfbox.pdmodel.PDDocument", "org.apache.pdfbox.io.RandomAccessInputStream")) {
            Logger logger = (Logger) LoggerFactory.getLogger(name);
            logger.addAppender(pdfboxLog);
            watched.add(logger);
        }
    }

    @AfterEach
    void stopWatching() {
        watched.forEach(logger -> logger.detachAppender(pdfboxLog));
    }

    @Test
    void redactsSixV6DocumentsAtOnceAndEveryResultIsWhole() throws Exception {
        PdfBoxBurnFlatRedactionAdapter redaction = new PdfBoxBurnFlatRedactionAdapter(new ManyWordsOcr());
        RedactionOptions options = new RedactionOptions(true, true);
        int jobs = SAMPLES.size() * ROUNDS;
        ExecutorService pool = Executors.newFixedThreadPool(jobs);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        try {
            for (int round = 0; round < ROUNDS; round++) {
                for (String sample : SAMPLES) {
                    results.add(pool.submit(() -> {
                        byte[] source = sample(sample);
                        int pages;
                        try (PDDocument original = Loader.loadPDF(source)) {
                            pages = original.getNumberOfPages();
                        }
                        List<RedactionTarget> targets = new ArrayList<>();
                        for (int page = 1; page <= pages; page++) {
                            targets.add(RedactionTarget.of(page, 0.10, 0.10, 0.30, 0.04));
                            targets.add(RedactionTarget.of(page, 0.55, 0.60, 0.25, 0.05));
                        }
                        start.await();
                        RedactionOutput output = redaction.redact(new java.io.ByteArrayInputStream(source), targets, options);
                        try (var content = output.redactedPdfContent(); InputStream in = content.openStream();
                             PDDocument result = Loader.loadPDF(in.readAllBytes())) {
                            assertEquals(pages, result.getNumberOfPages(), sample + ": page count");
                            assertEquals(pages, output.pagesRendered(), sample + ": pages reported");
                            assertEquals(targets.size(), output.redactionsApplied(), sample + ": boxes reported");
                            PDFRenderer renderer = new PDFRenderer(result);
                            for (int page = 0; page < pages; page++) {
                                BufferedImage image = renderer.renderImageWithDPI(page, CHECK_DPI);
                                for (RedactionTarget target : targets) {
                                    if (target.pageNumber() != page + 1) continue;
                                    assertTrue(blackAt(image, target), sample + " page " + (page + 1) + ": box at "
                                            + target.left() + "," + target.top() + " is black");
                                }
                            }
                        }
                        return sample;
                    }));
                }
            }
            start.countDown();
            for (Future<String> result : results) result.get(5, TimeUnit.MINUTES);
        } finally {
            pool.shutdownNow();
        }

        assertEquals(jobs, results.size());
        List<String> lines = pdfboxLog.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertTrue(lines.stream().noneMatch(line -> line.contains("overwriting")), "overwrite warnings: " + lines);
        assertTrue(lines.stream().noneMatch(line -> line.contains("read() returns -1")), "short reads: " + lines);
    }

    private static byte[] sample(String name) throws Exception {
        try (InputStream in = ParallelRedactionV6Test.class.getResourceAsStream("/v6-sample/" + name)) {
            if (in == null) throw new IllegalStateException("Missing test file v6-sample/" + name);
            return in.readAllBytes();
        }
    }

    /** The middle of the box is black (the box itself, not only an edge). */
    private static boolean blackAt(BufferedImage image, RedactionTarget target) {
        int x = (int) Math.round((target.left() + target.width() / 2) * image.getWidth());
        int y = (int) Math.round((target.top() + target.height() / 2) * image.getHeight());
        int rgb = image.getRGB(x, y);
        return ((rgb >> 16) & 0xff) < 32 && ((rgb >> 8) & 0xff) < 32 && (rgb & 0xff) < 32;
    }

    /** A page of 600 short words: the text layer alone is more than 16 KB of drawing. */
    private static final class ManyWordsOcr implements OcrPort {
        @Override
        public OcrPageOutput recognize(OcrPageInput input) {
            StringBuilder text = new StringBuilder();
            List<OcrTextSpan> spans = new ArrayList<>();
            for (int i = 0; i < 600; i++) {
                int start = text.length();
                text.append("word").append(i);
                double left = 0.02 + (i % 20) * 0.048;
                double top = 0.02 + (i / 20) * 0.032;
                spans.add(new OcrTextSpan(start, text.length(), left, top, 0.04, 0.02, 0.9));
                text.append(' ');
            }
            return new OcrPageOutput(text.toString(), spans, 0.9);
        }
    }
}
