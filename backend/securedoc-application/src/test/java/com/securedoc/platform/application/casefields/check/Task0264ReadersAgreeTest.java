package com.securedoc.platform.application.casefields.check;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldType;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.port.out.TextExtractionPort.TextSpan;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactStatus;
import com.securedoc.platform.domain.artifact.ArtifactStorageReference;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.DocumentResult;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Result;
import com.securedoc.platform.domain.casefield.check.CaseFieldDocumentCheck.Source;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.Kind;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.document.DocumentType;
import com.securedoc.platform.domain.identity.ArtifactId;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.domain.vo.Checksum;
import com.securedoc.platform.domain.vo.FileName;
import com.securedoc.platform.domain.vo.MimeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0264 (F-c): a value only scans show may fill in the case only when the Python and the standard reading read
 * exactly its characters at the same place; anything else, a fallback or a failure included, is "not agreed".
 */
class Task0264ReadersAgreeTest {

    private static final TenantId TENANT = TenantId.generate();
    // Made-up value only.
    private static final String VALUE = "7299 0410 0075";

    private final Map<ReadingEngine, PageText> readings = new EnumMap<>(ReadingEngine.class);
    private final AtomicInteger reads = new AtomicInteger();
    private boolean pythonFallsBack;
    private boolean hasOriginal = true;
    private RuntimeException failure;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void capture() {
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(CaseFieldReadersAgree.class)).addAppender(logs); ((Logger) LoggerFactory.getLogger(CaseFieldPageReadings.class)).addAppender(logs); // 0269a: the unread lines
    }

    @AfterEach
    void release() {
        ((Logger) LoggerFactory.getLogger(CaseFieldReadersAgree.class)).detachAppender(logs); ((Logger) LoggerFactory.getLogger(CaseFieldPageReadings.class)).detachAppender(logs);
    }

    @Test
    @DisplayName("both readers read the value's characters at one place: they agree, and no value is logged")
    void agree() {
        readings.put(ReadingEngine.PYTHON, row("Contract", "7299", "0410", "0075"));
        readings.put(ReadingEngine.STANDARD, row("Contract", "72990410", "0075"));
        assertTrue(readersAgree().agree(document(), 1, VALUE));
        for (ILoggingEvent e : logs.list) {
            assertFalse(e.getFormattedMessage().contains("0075"), "a value in the log: " + e.getFormattedMessage());
        }
    }

    @Test
    @DisplayName("one character read differently, or a letter's case, by either reader: not agreed")
    void oneCharacterDiffers() {
        readings.put(ReadingEngine.PYTHON, row("Contract", "7299", "0410", "0075"));
        readings.put(ReadingEngine.STANDARD, row("Contract", "7299", "0410", "0076"));
        assertFalse(readersAgree().agree(document(), 1, VALUE));
        readings.put(ReadingEngine.PYTHON, row("Ref", "AB12C"));
        readings.put(ReadingEngine.STANDARD, row("Ref", "Ab12C"));
        assertFalse(readersAgree().agree(document(), 1, "AB12C"), "nothing folded: b is not B");
    }

    @Test
    @DisplayName("the same characters at two different places of the page: not agreed")
    void otherPlace() {
        readings.put(ReadingEngine.PYTHON, page(word("7299-0410-0075", 0.10, 0.10)));
        readings.put(ReadingEngine.STANDARD, page(word("7299-0410-0075", 0.60, 0.70)));
        assertFalse(readersAgree().agree(document(), 1, VALUE));
    }

    @Test
    @DisplayName("words on another row do not join the value")
    void otherRow() {
        readings.put(ReadingEngine.PYTHON, page(word("7299", 0.10, 0.10), word("04100075", 0.10, 0.30)));
        readings.put(ReadingEngine.STANDARD, page(word("7299", 0.10, 0.10), word("04100075", 0.10, 0.30)));
        assertFalse(readersAgree().agree(document(), 1, VALUE));
    }

    @Test
    @DisplayName("the Python reading fell back to the standard one: not agreed, and asked again next time")
    void fellBack() {
        readings.put(ReadingEngine.PYTHON, row("Contract", "7299", "0410", "0075"));
        readings.put(ReadingEngine.STANDARD, row("Contract", "7299", "0410", "0075"));
        pythonFallsBack = true;
        CaseFieldReadersAgree agree = readersAgree();
        Document document = document();
        assertFalse(agree.agree(document, 1, VALUE));
        assertTrue(logs.list.stream().anyMatch(e -> e.getFormattedMessage().contains("reason=FELL_BACK")));
        pythonFallsBack = false;
        assertTrue(agree.agree(document, 1, VALUE), "a failed reading is not kept");
    }

    @Test
    @DisplayName("no original, a failed reading, no page number or no characters: not agreed, nothing thrown")
    void failuresAreNotAgreed() {
        readings.put(ReadingEngine.PYTHON, row("Contract", "7299", "0410", "0075"));
        readings.put(ReadingEngine.STANDARD, row("Contract", "7299", "0410", "0075"));
        hasOriginal = false;
        assertFalse(readersAgree().agree(document(), 1, VALUE));
        hasOriginal = true;
        failure = new IllegalStateException("OCR failed");
        assertFalse(readersAgree().agree(document(), 1, VALUE));
        failure = null;
        assertFalse(readersAgree().agree(document(), null, VALUE));
        assertFalse(readersAgree().agree(document(), 1, " - "));
        assertFalse(readersAgree().agree(null, 1, VALUE));
    }

    @Test
    @DisplayName("an answer is kept: the page is read once per value")
    void answerKept() {
        readings.put(ReadingEngine.PYTHON, row("Contract", "7299", "0410", "0075"));
        readings.put(ReadingEngine.STANDARD, row("Contract", "7299", "0410", "0075"));
        CaseFieldReadersAgree agree = readersAgree();
        Document document = document();
        assertTrue(agree.agree(document, 1, VALUE));
        assertTrue(agree.agree(document, 1, VALUE));
        assertEquals(2, reads.get(), "one Python and one standard reading");
    }

    @Test
    @DisplayName("the view: a value only scans show carries readersAgree and is offered only when true; typed and entered carry none")
    void valuesCarryReadersAgree() {
        FieldSpec spec = FieldSpec.builder("contract_number", "Contract number", FieldType.NUMBER).build();
        UUID scan = UUID.randomUUID();
        UUID typed = UUID.randomUUID();
        List<DocumentResult> results = List.of(
                new DocumentResult(scan, "contract_number", Result.DIFFERENT, Source.OCR, 1, "729904100075"),
                new DocumentResult(typed, "contract_number", Result.DIFFERENT, Source.TYPED, 2, "729904100099"));
        List<DocumentResult> asked = new ArrayList<>();
        var agreed = CaseFieldCheckService.values(spec, Kind.DIGITS, List.of("729904100074"), results, true,
                d -> asked.add(d));
        assertNull(agreed.get(0).readersAgree(), "the entered value");
        assertEquals(Boolean.TRUE, agreed.get(1).readersAgree());
        assertTrue(agreed.get(1).offered(), "a scan value both readers agree on is offered");
        assertNull(agreed.get(2).readersAgree(), "a value a typed document shows");
        assertTrue(agreed.get(2).offered());
        assertEquals(List.of(results.get(0)), asked, "only the scan-only value is asked of the readers");

        var disagreed = CaseFieldCheckService.values(spec, Kind.DIGITS, List.of("729904100074"), results, true, d -> false);
        assertEquals(Boolean.FALSE, disagreed.get(1).readersAgree());
        assertFalse(disagreed.get(1).offered(), "readers disagree: not offered (fail closed)");

        var before = CaseFieldCheckService.values(spec, Kind.DIGITS, List.of("729904100074"), results, true);
        assertEquals(Boolean.FALSE, before.get(1).readersAgree(), "without the readers nothing agrees");
        assertFalse(before.get(1).offered());
    }

    @Test
    @DisplayName("ReadingScope.tracked says whether a page fell back, also from nested work, and leaves nothing behind")
    void tracked() {
        var plain = ReadingScope.tracked(ReadingEngine.PYTHON, () -> "x");
        assertFalse(plain.fellBack());
        var outer = ReadingScope.tracked(ReadingEngine.PYTHON, () -> {
            var inner = ReadingScope.tracked(ReadingEngine.PYTHON, () -> {
                ReadingScope.fellBack();
                return 1;
            });
            assertTrue(inner.fellBack());
            return inner.result();
        });
        assertTrue(outer.fellBack());
        ReadingScope.fellBack(); // outside any tracked work: nothing to say, nothing thrown
        assertFalse(ReadingScope.tracked(ReadingEngine.STANDARD, () -> 0).fellBack());
        assertEquals(ReadingEngine.STANDARD, ReadingScope.current());
    }

    // ---- helpers ----

    private CaseFieldReadersAgree readersAgree() {
        ArtifactRepository artifacts = new ArtifactRepository() {
            @Override public void save(Artifact artifact) { }
            @Override public java.util.Optional<Artifact> findByIdAndTenantId(ArtifactId id, TenantId t) {
                return java.util.Optional.empty();
            }
            @Override public List<Artifact> findByDocumentIdAndTenantId(DocumentId documentId, TenantId t) {
                if (!hasOriginal) return List.of();
                return List.of(Artifact.reconstitute(ArtifactId.generate(), TENANT, documentId, ArtifactType.ORIGINAL,
                        MimeType.of("application/pdf"), 10, Checksum.sha256("a".repeat(64)), Instant.now(),
                        ArtifactStatus.AVAILABLE, ArtifactStorageReference.of("local", "test", "original"), Instant.now()));
            }
        };
        StoragePort storage = new StoragePort() {
            @Override public ArtifactStorageReference store(TenantId t, String path, InputStream content, long size, String mime) {
                throw new AssertionError("nothing is stored here");
            }
            @Override public InputStream retrieve(ArtifactStorageReference reference) {
                return new ByteArrayInputStream(new byte[] {1});
            }
            @Override public void delete(ArtifactStorageReference reference) { }
        };
        TextExtractionPort extraction = (content, mimeType) -> {
            if (failure != null) throw failure;
            reads.incrementAndGet();
            ReadingEngine engine = ReadingScope.current();
            if (engine == ReadingEngine.PYTHON && pythonFallsBack) {
                ReadingScope.fellBack();
                engine = ReadingEngine.STANDARD;
            }
            PageText page = readings.get(engine);
            return new TextExtractionPort.TextExtractionOutput(List.of(page), page.text().length(), false, true);
        };
        return new CaseFieldReadersAgree(artifacts, storage, extraction);
    }

    private static Document document() {
        return Document.create(TENANT, PackageId.generate(), FileName.of("scan.pdf"), MimeType.of("application/pdf"), 10,
                Checksum.sha256("b".repeat(64)), DocumentType.PDF);
    }

    private record Word(String text, double left, double top) { }

    private static Word word(String text, double left, double top) {
        return new Word(text, left, top);
    }

    /** Words on one row, left to right. */
    private static PageText row(String... words) {
        Word[] placed = new Word[words.length];
        for (int i = 0; i < words.length; i++) placed[i] = word(words[i], 0.05 + 0.13 * i, 0.20);
        return page(placed);
    }

    private static PageText page(Word... words) {
        StringBuilder text = new StringBuilder();
        List<TextSpan> spans = new ArrayList<>();
        for (Word w : words) {
            if (!text.isEmpty()) text.append(' ');
            int start = text.length();
            text.append(w.text());
            spans.add(new TextSpan(start, text.length(), w.left(), w.top(), 0.012 * w.text().length(), 0.015, 0.9));
        }
        return new PageText(1, 1000, 1400, text.toString(), spans);
    }
}
