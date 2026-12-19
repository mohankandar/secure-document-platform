package com.securedoc.platform.application.find;

import com.securedoc.platform.application.pipeline.PageBatch;
import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.ChecksumPort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.find.FindResult.Outcome;
import com.securedoc.platform.domain.find.FindResult.Seen;
import com.securedoc.platform.domain.find.FindResult.Source;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;
import com.securedoc.platform.domain.identity.ArtifactId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Find's files: kept and read back equal, a batch run twice replaces its own part, and no stored byte is a value. */
class FindResultFilesTest {

    private static final TenantId TENANT = TenantId.generate();
    private static final DocumentId DOCUMENT = DocumentId.generate();
    private static final PackageId CASE = PackageId.generate();
    /** Made-up values the search saw on the page: none of them, or their digits, may be in a stored file. */
    private static final List<String> VALUES = List.of("412-55-7531", "412557531", "03/14/1962", "4111111111111111");

    private final MemoryFiles memory = new MemoryFiles();
    private final Map<String, byte[]> stored = memory.stored;
    private final FindResultFiles files = memory.findResultFiles();

    private static final UUID RECORD = UUID.fromString("5a1c0e7d-2b3f-4c8a-9d10-6e4f2a8b3c95");

    private static final Seen COVER = new Seen(1, EntityType.SSN, new BoundingBox(0.1, 0.2, 0.2, 0.02), Outcome.COVER,
            null, Source.RULE, true);
    private static final Seen VISIBLE = new Seen(1, EntityType.SSN, null, Outcome.VISIBLE, "OTHER_LABEL_CLAIMS",
            Source.RULE, false);
    private static final Seen PERSON = new Seen(2, EntityType.DATE_OF_BIRTH, new BoundingBox(0.3, 0.4, 0.1, 0.02),
            Outcome.PERSON, "CHARACTERS_UNSURE", Source.VISION, false);

    @Test
    void aKeptResultIsReadBackEqual() {
        FindResult result = new FindResult(DOCUMENT, "2026.12.2", Map.of("VISION", "model-a"), List.of(COVER, VISIBLE, PERSON))
                .withSearchRecord(RECORD);
        files.keep(CASE, TENANT, CorrelationId.generate(), result);
        assertEquals(Optional.of(result), files.kept(TENANT, DOCUMENT));
    }

    @Test
    void theSearchRecordIsKeptWithTheResultAndAResultWithoutOneIsNeverKept() {
        UUID record = UUID.fromString("3f2b8c1e-0a4d-4e7b-9c61-5d2e8f0a1b37");
        FindResult result = new FindResult(DOCUMENT, "1", Map.of(), List.of(COVER)).withSearchRecord(record);
        files.keep(CASE, TENANT, CorrelationId.generate(), result);
        assertEquals(record, files.kept(TENANT, DOCUMENT).orElseThrow().searchRecord());
        assertThrows(IllegalArgumentException.class, () -> files.keep(CASE, TENANT, CorrelationId.generate(),
                new FindResult(DOCUMENT, "1", Map.of(), List.of(PERSON))));
        assertEquals(Optional.of(result), files.kept(TENANT, DOCUMENT), "the kept result is left as it was");
    }

    @Test
    void keepingAgainReplacesTheResult() {
        files.keep(CASE, TENANT, CorrelationId.generate(), new FindResult(DOCUMENT, "1", Map.of(), List.of(COVER))
                .withSearchRecord(RECORD));
        FindResult again = new FindResult(DOCUMENT, "1", Map.of(), List.of(PERSON)).withSearchRecord(RECORD);
        files.keep(CASE, TENANT, CorrelationId.generate(), again);
        assertEquals(Optional.of(again), files.kept(TENANT, DOCUMENT));
    }

    @Test
    void aDocumentSearchedBeforeResultsWereKeptHasNone() {
        assertEquals(Optional.empty(), files.kept(TENANT, DOCUMENT));
    }

    @Test
    void aBatchRunTwiceReplacesOnlyItsOwnPartAndClearingLetsAllGo() {
        PageBatch pages12 = new PageBatch(UUID.randomUUID(), 1, 2);
        PageBatch pages34 = new PageBatch(UUID.randomUUID(), 3, 4);
        Seen page3 = new Seen(3, EntityType.SSN, null, Outcome.VISIBLE, "OTHER_LABEL_CLAIMS", Source.RULE, false);
        files.save(batch(pages12), List.of(VISIBLE));
        files.save(batch(pages34), List.of(page3));
        files.save(batch(pages12), List.of(VISIBLE));
        List<Seen> all = files.all(TENANT, DOCUMENT);
        assertEquals(2, all.size(), all.toString());
        assertTrue(all.containsAll(List.of(VISIBLE, page3)));
        files.clear(TENANT, DOCUMENT);
        assertEquals(List.of(), files.all(TENANT, DOCUMENT));
    }

    @Test
    void aChangedFileIsRefused() {
        files.keep(CASE, TENANT, CorrelationId.generate(), new FindResult(DOCUMENT, "1", Map.of(), List.of(COVER))
                .withSearchRecord(RECORD));
        stored.replaceAll((path, bytes) -> {
            byte[] changed = bytes.clone();
            changed[changed.length - 1] ^= 1;
            return changed;
        });
        assertThrows(IllegalStateException.class, () -> files.kept(TENANT, DOCUMENT));
    }

    @Test
    void noStoredByteIsAValue() {
        files.keep(CASE, TENANT, CorrelationId.generate(), new FindResult(DOCUMENT, "1", Map.of(),
                List.of(COVER, VISIBLE, PERSON)).withSearchRecord(RECORD));
        files.save(batch(new PageBatch(UUID.randomUUID(), 1, 2)), List.of(VISIBLE));
        assertFalse(stored.isEmpty());
        for (byte[] bytes : stored.values()) {
            String text = new String(bytes, StandardCharsets.ISO_8859_1);
            for (String value : VALUES) assertFalse(text.contains(value), "a value in a stored file: " + value);
            assertFalse(text.contains("7531"), "the last four of a value in a stored file");
        }
    }

    private static PageBatchCommand batch(PageBatch pages) {
        return new PageBatchCommand(pages, DOCUMENT, CASE, TENANT, CorrelationId.generate());
    }
}
