package com.securedoc.platform.application.casefields.check;

import com.securedoc.platform.application.extraction.service.TextExtractionService;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.casefield.check.CaseFieldTextCheck.DocumentText;
import com.securedoc.platform.domain.document.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Task 0107: the text LexaVault already read from a document (its own text and OCR, one stored text per document), page by
 * page. A document whose text can't be read counts as a document without the value: the check fails closed (a case where
 * nothing can be read goes to Review), it never passes on missing text.
 */
public final class CaseDocumentTexts {
    private static final Logger log = LoggerFactory.getLogger(CaseDocumentTexts.class);
    static final long MAX_TEXT_BYTES = 20L * 1024 * 1024;
    private static final Pattern PAGE_SPLIT = Pattern.compile(Pattern.quote(TextExtractionService.PAGE_SEPARATOR));

    private final ArtifactRepository artifacts;
    private final StoragePort storage;

    public CaseDocumentTexts(ArtifactRepository artifacts, StoragePort storage) {
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
    }

    public DocumentText read(Document document) {
        List<Artifact> texts = artifacts.findByDocumentIdAndTenantId(document.id(), document.tenantId()).stream()
                .filter(a -> a.artifactType() == ArtifactType.EXTRACTED_TEXT && a.isAvailable())
                .toList();
        if (texts.size() != 1) {
            log.info("CASE_FIELD_CHECK_TEXT_UNREAD document={} reason=TEXT_COUNT count={}", document.id(), texts.size());
            return new DocumentText(document.id().value(), List.of());
        }
        Artifact text = texts.get(0);
        if (text.sizeBytes() > MAX_TEXT_BYTES) {
            log.info("CASE_FIELD_CHECK_TEXT_UNREAD document={} reason=TOO_LARGE", document.id());
            return new DocumentText(document.id().value(), List.of());
        }
        try (InputStream in = storage.retrieve(text.storageReference())) {
            String all = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new DocumentText(document.id().value(), List.of(PAGE_SPLIT.split(all, -1)));
        } catch (Exception e) {
            log.warn("CASE_FIELD_CHECK_TEXT_UNREAD document={} reason=READ_FAILED error={}", document.id(),
                    e.getClass().getSimpleName());
            return new DocumentText(document.id().value(), List.of());
        }
    }
}
