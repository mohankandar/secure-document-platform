package com.securedoc.platform.application.reading;

import com.securedoc.platform.application.detection.service.VisionFindings;
import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.application.port.out.TextExtractionPort.ExtractionSource;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegion;
import com.securedoc.platform.application.port.out.TextExtractionPort.VisualRegionType;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The document's page readings ({@link ArtifactType#PAGE_READING}), one file per page, stored like every other file
 * of the document: encrypted with the customer's key, checksummed, never downloaded, erased with the case and deleted
 * when the document is processed again. Reading a page again replaces its file. A file that is changed, of another
 * format, or a second file of the same page is refused (fail closed).
 */
public final class PageReadingFiles {

    /** 1: stamp, text, character places, visual regions, then the picture AI's result if any. */
    static final int FORMAT = 1;

    private final PageBatchFiles files;

    public PageReadingFiles(PageBatchFiles files) {
        this.files = Objects.requireNonNull(files);
    }

    /**
     * Keeps this page's reading, replacing the one kept before. A reading with no picture AI result keeps the one the
     * page's earlier reading holds, so the page's text read again never loses what the picture AI found there.
     */
    public void keep(PackageId caseId, TenantId tenant, DocumentId document, CorrelationId correlation,
                     PageReading reading) {
        if (reading.vision() == null) {
            PageReading before = null;
            try {
                before = kept(tenant, document, java.util.Set.of(reading.page())).get(reading.page());
            } catch (RuntimeException refused) {
                // A refused file holds nothing that can be trusted to carry over.
            }
            if (before != null && before.vision() != null) reading = reading.withVision(before.vision());
        }
        PageReading keeping = reading;
        PageBatchCommand page = new PageBatchCommand(new PageBatch(UUID.randomUUID(), keeping.page(), keeping.page()),
                document, caseId, tenant, correlation);
        files.discardWhere(ArtifactType.PAGE_READING, document, tenant, name -> pageOf(name) == keeping.page());
        files.save(ArtifactType.PAGE_READING, page, prefix(keeping.page()), out -> write(out, keeping));
    }

    /** These pages' readings, by page; a page with none is left out. Only these pages' files are opened. */
    public Map<Integer, PageReading> kept(TenantId tenant, DocumentId document, java.util.Set<Integer> pages) {
        Map<Integer, PageReading> byPage = new TreeMap<>();
        for (PageReading reading : files.loadWhere(ArtifactType.PAGE_READING, document, tenant,
                name -> pages.contains(pageOf(name)), PageReadingFiles::read)) {
            if (!pages.contains(reading.page())) throw new IllegalStateException("A page reading is of another page");
            if (byPage.put(reading.page(), reading) != null) {
                throw new IllegalStateException("A page has more than one reading");
            }
        }
        return byPage;
    }

    /**
     * These pages' readings, by page, each page on its own: a page whose file is refused is left out (it is read again)
     * and the others are still used. For after {@link #kept(TenantId, DocumentId, java.util.Set)} refused.
     */
    public Map<Integer, PageReading> keptEach(TenantId tenant, DocumentId document, java.util.Set<Integer> pages) {
        Map<Integer, PageReading> byPage = new TreeMap<>();
        for (int page : pages) {
            try {
                byPage.putAll(kept(tenant, document, java.util.Set.of(page)));
            } catch (RuntimeException refused) {
                // This page is read again.
            }
        }
        return byPage;
    }

    /** A page reading's file is named after its page ("p12-" then its id), so one page is found without the rest. */
    static String prefix(int page) {
        return "p" + page + "-";
    }

    /** The page a stored file's name says; 0 when it names none. */
    static int pageOf(String name) {
        java.util.regex.Matcher m = NAME.matcher(name);
        return m.lookingAt() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("p([1-9][0-9]{0,5})-");

    /** Every page reading of the document, by page; empty when none was kept. */
    public Map<Integer, PageReading> kept(TenantId tenant, DocumentId document) {
        Map<Integer, PageReading> byPage = new TreeMap<>();
        for (PageReading reading : files.loadAll(ArtifactType.PAGE_READING, document, tenant, PageReadingFiles::read)) {
            if (byPage.put(reading.page(), reading) != null) {
                throw new IllegalStateException("A page has more than one reading");
            }
        }
        return byPage;
    }

    /** Lets every page reading of the document go. */
    public void discard(TenantId tenant, DocumentId document) {
        files.discard(ArtifactType.PAGE_READING, document, tenant);
    }

    static void write(DataOutputStream out, PageReading reading) throws IOException {
        out.writeInt(FORMAT);
        PageReading.Stamp stamp = reading.stamp();
        PageBatchFiles.writeText(out, stamp.reader());
        PageBatchFiles.writeText(out, stamp.engine());
        PageBatchFiles.writeText(out, stamp.engineVersion());
        out.writeInt(stamp.dpi());
        PageBatchFiles.writeText(out, stamp.modes());
        PageText text = reading.text();
        out.writeInt(text.pageNumber());
        out.writeInt(text.width());
        out.writeInt(text.height());
        PageBatchFiles.writeText(out, text.source().name());
        out.writeDouble(text.sourceConfidence());
        PageBatchFiles.writeText(out, text.text());
        out.writeInt(text.spans().size());
        for (TextSpan span : text.spans()) {
            out.writeInt(span.startOffset());
            out.writeInt(span.endOffset());
            out.writeDouble(span.left());
            out.writeDouble(span.top());
            out.writeDouble(span.width());
            out.writeDouble(span.height());
            out.writeDouble(span.confidence());
            out.writeBoolean(span.fromField());
            out.writeDouble(span.glyphTop());
            out.writeDouble(span.glyphBottom());
        }
        out.writeInt(text.visualRegions().size());
        for (VisualRegion region : text.visualRegions()) {
            PageBatchFiles.writeText(out, region.type().name());
            out.writeDouble(region.left());
            out.writeDouble(region.top());
            out.writeDouble(region.width());
            out.writeDouble(region.height());
            out.writeDouble(region.confidence());
        }
        out.writeBoolean(reading.vision() != null);
        if (reading.vision() != null) VisionFindings.write(out, reading.vision());
    }

    static PageReading read(DataInputStream in) throws IOException {
        if (in.readInt() != FORMAT) throw new IllegalStateException("Unknown page reading format");
        PageReading.Stamp stamp = new PageReading.Stamp(PageBatchFiles.readText(in), PageBatchFiles.readText(in),
                PageBatchFiles.readText(in), in.readInt(), PageBatchFiles.readText(in));
        int page = in.readInt();
        int width = in.readInt();
        int height = in.readInt();
        ExtractionSource source = ExtractionSource.valueOf(PageBatchFiles.readText(in));
        double confidence = in.readDouble();
        String content = PageBatchFiles.readText(in);
        int spanCount = in.readInt();
        List<TextSpan> spans = new ArrayList<>(Math.max(0, Math.min(spanCount, 100_000)));
        for (int i = 0; i < spanCount; i++) {
            spans.add(new TextSpan(in.readInt(), in.readInt(), in.readDouble(), in.readDouble(), in.readDouble(),
                    in.readDouble(), in.readDouble(), in.readBoolean(), in.readDouble(), in.readDouble()));
        }
        int regionCount = in.readInt();
        List<VisualRegion> regions = new ArrayList<>(Math.max(0, Math.min(regionCount, 10_000)));
        for (int i = 0; i < regionCount; i++) {
            regions.add(new VisualRegion(VisualRegionType.valueOf(PageBatchFiles.readText(in)), in.readDouble(),
                    in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble()));
        }
        PageText text = new PageText(page, width, height, content, spans, regions, source, confidence);
        return new PageReading(page, stamp, text, in.readBoolean() ? VisionFindings.read(in) : null);
    }
}
