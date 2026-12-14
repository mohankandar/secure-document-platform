package com.securedoc.platform.application.casefields.check;

import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.document.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Tasks 0264 and 0269a: one page of a document's original read again by OCR with a given reader (Python or standard),
 * for the field check. A page the Python reading did not read itself (the reading service fell back) is not a Python
 * reading: empty. Readings are kept in memory, the newest {@link #KEPT_PAGES} (per document, page and reader), so the gate
 * and the Review screen read a page once; a failed reading is not kept. Nothing of the page is logged.
 */
public class CaseFieldPageReadings {
    private static final Logger log = LoggerFactory.getLogger(CaseFieldPageReadings.class);
    static final int KEPT_PAGES = 64;

    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final TextExtractionPort extraction;
    private final Map<String, PageText> kept = new LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, PageText> eldest) {
            return size() > KEPT_PAGES;
        }
    };

    public CaseFieldPageReadings(ArtifactRepository artifacts, StoragePort storage, TextExtractionPort extraction) {
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.extraction = Objects.requireNonNull(extraction);
    }

    /** Page {@code page} of {@code document}'s original as {@code engine} reads it; empty when it was not read so. */
    public Optional<PageText> read(Document document, int page, ReadingEngine engine) {
        String key = document.id() + "/" + page + "/" + engine;
        synchronized (kept) {
            PageText known = kept.get(key);
            if (known != null) return Optional.of(known);
        }
        Optional<PageText> read = readNow(document, page, engine);
        read.ifPresent(p -> {
            synchronized (kept) {
                kept.put(key, p);
            }
        });
        return read;
    }

    private Optional<PageText> readNow(Document document, int page, ReadingEngine engine) {
        Optional<Artifact> original = artifacts.findByDocumentIdAndTenantId(document.id(), document.tenantId()).stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable() && a.storageReference() != null)
                .findFirst();
        if (original.isEmpty()) return unread(document, page, engine, "NO_ORIGINAL");
        try (InputStream in = storage.retrieve(original.get().storageReference())) {
            ReadingScope.Tracked<TextExtractionPort.TextExtractionOutput> read = ReadingScope.tracked(engine,
                    () -> extraction.extractByOcr(in, document.mimeType().value(), Set.of(page)));
            if (read.fellBack()) return unread(document, page, engine, "FELL_BACK");
            Optional<PageText> text = read.result().pages().stream().filter(p -> p.pageNumber() == page).findFirst();
            return text.isPresent() ? text : unread(document, page, engine, "NO_PAGE");
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return unread(document, page, engine, e.getClass().getSimpleName());
        }
    }

    private static Optional<PageText> unread(Document document, int page, ReadingEngine engine, String reason) {
        log.info("CASE_FIELD_CHECK_READERS_UNREAD document={} page={} reading={} reason={}", document.id(), page, engine,
                reason);
        return Optional.empty();
    }
}
