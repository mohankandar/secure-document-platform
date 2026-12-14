package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOptions;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionOutput;
import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.ReplayableContent;
import com.securedoc.platform.application.port.out.TestMarkPort.Check;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0343a (owner 12 Dec 14:00): the test mark is stamped on a finished copy after every check, and the fail-closed
 * check proves the stamp added only the mark. Any other change (text, a picture, a fill, a changed stream, a page, the
 * file information, a resource) fails. Synthetic values only.
 */
class PdfBoxTestMarkTest {

    private static final String SSN = "219-09-9999";
    private static final List<RedactionTarget> TARGETS = List.of(RedactionTarget.of(1, 0.3, 0.45, 0.4, 0.06),
            RedactionTarget.of(1, 0.02, 0.9, 0.2, 0.06));

    private final PdfBoxBurnFlatRedactionAdapter engine = new PdfBoxBurnFlatRedactionAdapter();
    private final PdfBoxTestMark mark = new PdfBoxTestMark();

    {
        engine.clock = Clock.fixed(Instant.parse("2026-12-12T00:00:00Z"), ZoneOffset.UTC);
    }

    @Test
    void aStampAddsOnlyTheMarkAndPassesTheCheck() throws Exception {
        byte[] finished = finished();
        byte[] stamped = stamp(finished);

        assertEquals(Check.passed(), mark.onlyTheMark(new Bytes(finished), new Bytes(stamped)));
        try (PDDocument a = Loader.loadPDF(finished); PDDocument b = Loader.loadPDF(stamped)) {
            assertFalse(a.getDocumentInformation().getCOSObject().getBoolean(NonProductionMark.FLAG, false));
            assertTrue(b.getDocumentInformation().getCOSObject().getBoolean(NonProductionMark.FLAG, false));
            assertEquals(new PDFTextStripper().getText(a), new PDFTextStripper().getText(b));
            for (int page = 0; page < a.getNumberOfPages(); page++) {
                BufferedImage without = new PDFRenderer(a).renderImageWithDPI(page, 60);
                BufferedImage with = new PDFRenderer(b).renderImageWithDPI(page, 60);
                assertTrue(differs(without, with), "page " + (page + 1) + " shows the mark");
            }
        }
        assertFalse(new String(stamped, StandardCharsets.ISO_8859_1).contains("PRODUCTION USE"), "drawn, never text");
    }

    @Test
    void theStampNeverTouchesARedactionBox() throws Exception {
        byte[] finished = finished();
        try (PDDocument a = Loader.loadPDF(finished); PDDocument b = Loader.loadPDF(stamp(finished))) {
            BufferedImage without = new PDFRenderer(a).renderImageWithDPI(0, 100);
            BufferedImage with = new PDFRenderer(b).renderImageWithDPI(0, 100);
            for (RedactionTarget t : TARGETS) {
                for (int y = (int) Math.floor(t.top() * with.getHeight()); y < (t.top() + t.height()) * with.getHeight(); y++) {
                    for (int x = (int) Math.floor(t.left() * with.getWidth()); x < (t.left() + t.width()) * with.getWidth(); x++) {
                        assertEquals(without.getRGB(x, y), with.getRGB(x, y), "box pixel " + x + "," + y);
                    }
                }
            }
        }
    }

    @Test
    void anUnstampedCopyIsNotTakenForAStampedOne() throws Exception {
        byte[] finished = finished();
        assertEquals("INFORMATION_CHANGED", why(finished, finished));
    }

    @Test
    void textAPictureOrAFillInTheMarkStreamFails() throws Exception {
        byte[] finished = finished();
        byte[] stamped = stamp(finished);
        assertEquals("MARK_OPERATOR", why(finished, lastStream(stamped, "\nBT ET\n")));
        assertEquals("MARK_OPERATOR", why(finished, lastStream(stamped, "\n0 0 10 10 re f\n")));
        assertEquals("MARK_OPERATOR", why(finished, lastStream(stamped, "\nq 10 0 0 10 0 0 cm /Im9 Do Q\n")));
        assertEquals("MARK_OPERATOR", why(finished, lastStream(stamped, "\nBI /W 1 /H 1 /CS /G /BPC 8 ID \u0000 EI\n")));
    }

    @Test
    void aChangedOrAddedStreamFails() throws Exception {
        byte[] finished = finished();
        byte[] stamped = stamp(finished);
        assertEquals("STREAM_CHANGED", why(finished, edit(stamped, doc -> {
            List<PDStream> streams = streams(doc.getPage(1));
            streams.set(1, stream(doc, read(streams.get(1)) + "\n"));
            doc.getPage(1).setContents(streams);
        })));
        assertEquals("STREAMS_CHANGED", why(finished, edit(stamped, doc -> {
            List<PDStream> streams = streams(doc.getPage(1));
            streams.add(stream(doc, "q Q"));
            doc.getPage(1).setContents(streams);
        })));
    }

    @Test
    void aPageTheFileInformationOrThePageShapeChangedFails() throws Exception {
        byte[] finished = finished();
        byte[] stamped = stamp(finished);
        assertEquals("PAGE_COUNT", why(finished, edit(stamped, doc -> doc.addPage(new PDPage(PDRectangle.LETTER)))));
        assertEquals("INFORMATION_CHANGED", why(finished, edit(stamped, doc -> doc.getDocumentInformation().setTitle("x"))));
        assertEquals("PAGE_SHAPE_CHANGED", why(finished, edit(stamped, doc -> doc.getPage(1).setRotation(90))));
        assertEquals("ANNOTATIONS_CHANGED", why(finished, edit(stamped, doc -> {
            try {
                doc.getPage(1).getAnnotations().add(new PDAnnotationText());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        })));
    }

    @Test
    void aNewFontOrASecondGraphicsStateFails() throws Exception {
        byte[] finished = finished();
        byte[] stamped = stamp(finished);
        assertEquals("RESOURCES_CHANGED", why(finished, edit(stamped, doc -> {
            PDResources resources = doc.getPage(1).getResources();
            resources.add(new PDType1Font(Standard14Fonts.FontName.COURIER));
        })));
        assertEquals("GRAPHICS_STATES_CHANGED", why(finished, edit(stamped, doc -> {
            PDResources resources = doc.getPage(1).getResources();
            resources.add(new PDExtendedGraphicsState());
        })));
    }

    @Test
    void anUnreadableCopyFails() throws Exception {
        byte[] finished = finished();
        assertEquals(Check.failed(0, "UNREADABLE"),
                mark.onlyTheMark(new Bytes(finished), new Bytes("not a pdf".getBytes(StandardCharsets.US_ASCII))));
    }

    @Test
    void stampingTwiceGivesTheSameMarkedPages() throws Exception {
        byte[] finished = finished();
        try (PDDocument a = Loader.loadPDF(stamp(finished)); PDDocument b = Loader.loadPDF(stamp(finished))) {
            assertEquals(a.getNumberOfPages(), b.getNumberOfPages());
            for (int page = 0; page < a.getNumberOfPages(); page++) {
                assertFalse(differs(new PDFRenderer(a).renderImageWithDPI(page, 60),
                        new PDFRenderer(b).renderImageWithDPI(page, 60)), "page " + (page + 1));
            }
        }
        assertNotEquals(0, finished.length);
    }

    // ------------------------------------------------------------------------------------------------------- helpers

    private String why(byte[] finished, byte[] stamped) {
        Check check = mark.onlyTheMark(new Bytes(finished), new Bytes(stamped));
        assertFalse(check.onlyTheMark(), "must fail closed");
        return check.why();
    }

    private byte[] stamp(byte[] finished) throws IOException {
        try (ReplayableContent out = mark.stamp(new Bytes(finished), TARGETS); InputStream in = out.openStream()) {
            return in.readAllBytes();
        }
    }

    /** The burned copy, unmarked, as every check reads it. */
    private byte[] finished() throws IOException {
        RedactionOutput output = engine.redact(new ByteArrayInputStream(input()), TARGETS, RedactionOptions.IMAGE_ONLY);
        try (ReplayableContent content = output.redactedPdfContent(); InputStream in = content.openStream()) {
            return in.readAllBytes();
        }
    }

    /** Page 1 is redacted; 2 is ordinary text; 3 is turned; 4 is blank. */
    @SuppressWarnings("deprecation")
    private static byte[] input() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String text : List.of("Loan file " + SSN, "SECOND PAGE STAYS TEXT", "TURNED PAGE")) {
                PDPage page = new PDPage(PDRectangle.LETTER);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    cs.newLineAtOffset(100, 500);
                    cs.showText(text);
                    cs.endText();
                }
            }
            doc.getPage(2).setRotation(90);
            doc.addPage(new PDPage(PDRectangle.LETTER));
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** The stamped copy with {@code extra} added to page 2's last stream (the mark's own). */
    private static byte[] lastStream(byte[] stamped, String extra) throws IOException {
        return edit(stamped, doc -> {
            List<PDStream> streams = streams(doc.getPage(1));
            int last = streams.size() - 1;
            streams.set(last, stream(doc, read(streams.get(last)) + extra));
            doc.getPage(1).setContents(streams);
        });
    }

    private static byte[] edit(byte[] pdf, Consumer<PDDocument> change) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            change.accept(doc);
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static List<PDStream> streams(PDPage page) {
        List<PDStream> out = new ArrayList<>();
        Iterator<PDStream> it = page.getContentStreams();
        while (it.hasNext()) out.add(it.next());
        return out;
    }

    private static String read(PDStream stream) {
        try (InputStream in = stream.createInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PDStream stream(PDDocument doc, String text) {
        PDStream stream = new PDStream(doc);
        try (OutputStream out = stream.createOutputStream(COSName.FLATE_DECODE)) {
            out.write(text.getBytes(StandardCharsets.ISO_8859_1));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return stream;
    }

    private static boolean differs(BufferedImage a, BufferedImage b) {
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) if (a.getRGB(x, y) != b.getRGB(x, y)) return true;
        }
        return false;
    }

    private record Bytes(byte[] bytes) implements ReplayableContent {
        @Override public InputStream openStream() { return new ByteArrayInputStream(bytes); }
        @Override public long contentLength() { return bytes.length; }
        @Override public void close() { }
    }
}
