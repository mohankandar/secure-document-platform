package com.securedoc.platform.infrastructure.redaction;

import com.securedoc.platform.application.port.out.PdfRedactionPort.RedactionTarget;
import com.securedoc.platform.application.port.out.ReplayableContent;
import com.securedoc.platform.application.port.out.TestMarkPort;
import com.securedoc.platform.infrastructure.pdf.PdfBoxTempFileSupport;
import com.securedoc.platform.infrastructure.pdf.TempFileCleanup;
import com.securedoc.platform.infrastructure.pdf.TempFileReplayableContent;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Task 0343a (owner 12 Dec 14:00): the test mark stamped on a finished copy that every check has already read without
 * it, and the fail-closed check that the stamp added only the mark. The stamp is {@link NonProductionMark#draw} on every
 * page (which wraps the page's own streams in {@code q} ... {@code Q} and appends one stream of its own) and the file
 * flag. Only under a licence for tests; a production licence never reaches this class.
 */
public final class PdfBoxTestMark implements TestMarkPort {

    /** The drawing operators the mark's own stream may hold: state, clip, colour, transform, line style, path, stroke. */
    static final Set<String> MARK_OPERATORS = Set.of("q", "Q", "cm", "w", "J", "j", "gs", "RG", "re", "W", "W*", "n",
            "m", "l", "S");

    /** Resource kinds compared name by name; ExtGState may gain the mark's one entry. */
    private static final List<COSName> RESOURCE_KINDS = List.of(COSName.FONT, COSName.XOBJECT, COSName.COLORSPACE,
            COSName.PATTERN, COSName.SHADING, COSName.PROPERTIES);

    @Override
    public ReplayableContent stamp(ReplayableContent finished, List<RedactionTarget> targets) {
        Objects.requireNonNull(finished);
        List<RedactionTarget> boxes = targets == null ? List.of() : targets;
        Path output = null;
        try (InputStream in = finished.openStream();
             PdfBoxTempFileSupport.StagedPdf staged = PdfBoxTempFileSupport.stage(in, "lexavault-test-mark-in-")) {
            PDDocument document = staged.document();
            for (int i = 0; i < document.getNumberOfPages(); i++) {
                int number = i + 1;
                NonProductionMark.draw(document, document.getPage(i),
                        boxes.stream().filter(t -> t.pageNumber() == number).toList());
            }
            NonProductionMark.flag(document);
            output = PdfBoxTempFileSupport.newOutputPath("lexavault-test-mark-out-");
            PdfBoxTempFileSupport.saveInto(document, output);
            ReplayableContent stamped = TempFileReplayableContent.owned(output);
            output = null;
            return stamped;
        } catch (IOException e) {
            throw new IllegalStateException("The test mark could not be stamped", e);
        } finally {
            if (output != null) TempFileCleanup.deleteQuietly(output, "TEST_MARK");
        }
    }

    @Override
    public Check onlyTheMark(ReplayableContent finished, ReplayableContent stamped) {
        try (InputStream a = finished.openStream();
             PdfBoxTempFileSupport.StagedPdf before = PdfBoxTempFileSupport.stage(a, "lexavault-test-mark-before-");
             InputStream b = stamped.openStream();
             PdfBoxTempFileSupport.StagedPdf after = PdfBoxTempFileSupport.stage(b, "lexavault-test-mark-after-")) {
            return compare(before.document(), after.document());
        } catch (IOException | RuntimeException e) {
            return Check.failed(0, "UNREADABLE");
        }
    }

    static Check compare(PDDocument before, PDDocument after) throws IOException {
        if (before.getNumberOfPages() != after.getNumberOfPages()) return Check.failed(0, "PAGE_COUNT");
        if (!sameInformation(before, after)) return Check.failed(0, "INFORMATION_CHANGED");
        for (int i = 0; i < before.getNumberOfPages(); i++) {
            int number = i + 1;
            PDPage was = before.getPage(i);
            PDPage now = after.getPage(i);
            if (!Objects.equals(String.valueOf(was.getMediaBox()), String.valueOf(now.getMediaBox()))
                    || !Objects.equals(String.valueOf(was.getCropBox()), String.valueOf(now.getCropBox()))
                    || was.getRotation() != now.getRotation()) {
                return Check.failed(number, "PAGE_SHAPE_CHANGED");
            }
            if (was.getAnnotations().size() != now.getAnnotations().size()) return Check.failed(number, "ANNOTATIONS_CHANGED");
            String streams = onlyTheMarkStreamAdded(streams(was), streams(now));
            if (streams != null) return Check.failed(number, streams);
            String resources = sameResources(was.getResources(), now.getResources());
            if (resources != null) return Check.failed(number, resources);
            if (!text(before, number).equals(text(after, number))) return Check.failed(number, "TEXT_CHANGED");
        }
        return Check.passed();
    }

    /**
     * Null when {@code now} is {@code was} wrapped as the mark wraps it (a stream of {@code q} only before, the page's
     * own streams byte for byte, a stream of {@code Q} only after) followed by exactly one stream of the mark's own
     * drawing operators; a page with no streams gets the mark's stream alone. Otherwise a short reason.
     */
    static String onlyTheMarkStreamAdded(List<byte[]> was, List<byte[]> now) throws IOException {
        int own = was.size();
        if (own == 0) {
            if (now.size() != 1) return "STREAMS_CHANGED";
        } else {
            if (now.size() != own + 3) return "STREAMS_CHANGED";
            if (!only(now.get(0), Set.of("q"))) return "STREAMS_CHANGED";
            for (int s = 0; s < own; s++) {
                if (!Arrays.equals(was.get(s), now.get(s + 1))) return "STREAM_CHANGED";
            }
            if (!only(now.get(own + 1), Set.of("Q"))) return "STREAMS_CHANGED";
        }
        return only(now.get(now.size() - 1), MARK_OPERATORS) ? null : "MARK_OPERATOR";
    }

    /** True when every operator in the stream is one of {@code allowed} (inline images are refused). */
    private static boolean only(byte[] stream, Set<String> allowed) throws IOException {
        for (Object token : new PDFStreamParser(stream).parse()) {
            if (token instanceof Operator operator && !allowed.contains(operator.getName())) return false;
        }
        return true;
    }

    private static List<byte[]> streams(PDPage page) throws IOException {
        List<byte[]> out = new ArrayList<>();
        Iterator<PDStream> it = page.getContentStreams();
        while (it.hasNext()) {
            try (InputStream in = it.next().createInputStream()) {
                out.add(in.readAllBytes());
            }
        }
        return out;
    }

    /** Null when every resource is the same (by name, and by raw bytes for streams) and ExtGState gained one entry. */
    static String sameResources(PDResources was, PDResources now) throws IOException {
        COSDictionary a = was == null ? new COSDictionary() : was.getCOSObject();
        COSDictionary b = now == null ? new COSDictionary() : now.getCOSObject();
        for (COSName kind : RESOURCE_KINDS) {
            COSDictionary ka = sub(a, kind);
            COSDictionary kb = sub(b, kind);
            if (!names(ka).equals(names(kb))) return "RESOURCES_CHANGED";
            for (COSName name : ka.keySet()) {
                if (!Arrays.equals(digest(ka.getDictionaryObject(name)), digest(kb.getDictionaryObject(name)))) {
                    return "RESOURCES_CHANGED";
                }
            }
        }
        Set<String> gsBefore = names(sub(a, COSName.EXT_G_STATE));
        Set<String> gsAfter = names(sub(b, COSName.EXT_G_STATE));
        if (!gsAfter.containsAll(gsBefore) || gsAfter.size() != gsBefore.size() + 1) return "GRAPHICS_STATES_CHANGED";
        Set<COSName> otherKinds = new HashSet<>(b.keySet());
        otherKinds.removeAll(RESOURCE_KINDS);
        otherKinds.remove(COSName.EXT_G_STATE);
        otherKinds.remove(COSName.PROC_SET);
        Set<COSName> otherBefore = new HashSet<>(a.keySet());
        otherBefore.removeAll(RESOURCE_KINDS);
        otherBefore.remove(COSName.EXT_G_STATE);
        otherBefore.remove(COSName.PROC_SET);
        return otherKinds.equals(otherBefore) ? null : "RESOURCES_CHANGED";
    }

    private static COSDictionary sub(COSDictionary resources, COSName kind) {
        COSBase value = resources.getDictionaryObject(kind);
        return value instanceof COSDictionary d ? d : new COSDictionary();
    }

    private static Set<String> names(COSDictionary dictionary) {
        Set<String> out = new TreeSet<>();
        for (COSName name : dictionary.keySet()) out.add(name.getName());
        return out;
    }

    /** A stream's raw bytes and its dictionary's keys; anything else by its written form. */
    private static byte[] digest(COSBase value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (value instanceof COSStream stream) {
            try (InputStream in = stream.createRawInputStream()) {
                in.transferTo(bytes);
            }
            bytes.write(String.valueOf(new TreeSet<>(names(stream))).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } else {
            bytes.write(String.valueOf(value).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The file information is the same apart from the mark's flag, which the stamped copy carries. */
    private static boolean sameInformation(PDDocument before, PDDocument after) {
        COSDictionary a = before.getDocumentInformation().getCOSObject();
        COSDictionary b = after.getDocumentInformation().getCOSObject();
        if (!b.getBoolean(NonProductionMark.FLAG, false)) return false;
        Set<COSName> keys = new HashSet<>(a.keySet());
        keys.addAll(b.keySet());
        keys.remove(NonProductionMark.FLAG);
        for (COSName key : keys) {
            if (!Objects.equals(String.valueOf(a.getDictionaryObject(key)), String.valueOf(b.getDictionaryObject(key)))) {
                return false;
            }
        }
        return true;
    }

    private static String text(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(document);
    }
}
