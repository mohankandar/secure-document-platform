package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.record.RedactionRecord;
import com.securedoc.platform.application.record.RedactionRecordService;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Task 0294 (R7): the redaction record of a delivered document, for the entity the person is signed in to (never from the
 * request). {@code REDACTION_RECORD_VIEW}: IT Administrator and Business Administrator. Opening a record and downloading
 * its PDF are audited ({@code REDACTION_RECORD_VIEWED}); another entity's document is not found.
 */
@RestController
@RequestMapping("/api/v1/redaction-records")
public class RedactionRecordController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RedactionRecordService service;
    private final RequestContextResolver contextResolver;

    public RedactionRecordController(RedactionRecordService service, RequestContextResolver contextResolver) {
        this.service = service;
        this.contextResolver = contextResolver;
    }

    /** One record: its header and its body (items, pages a person finished, checks) as stored. */
    public record RecordBody(UUID packageId, UUID documentId, int exportCycle, Integer pageCount, String fileChecksum,
                             String fileChecksumAlgorithm, long fileSize, String destination, Instant deliveredAt,
                             int formatVersion, String recordSha256, JsonNode body) {
        static RecordBody of(RedactionRecord r) {
            return new RecordBody(r.packageId(), r.documentId(), r.exportCycle(), r.pageCount(), r.fileChecksum(),
                    r.fileChecksumAlgorithm(), r.fileSize(), r.destination(), r.deliveredAt(), r.formatVersion(),
                    r.recordSha256(), JSON.readTree(r.body()));
        }
    }

    /** {@code recorded} false: the document is the entity's but has no record (delivered before records were kept). */
    public record DocumentRecords(boolean recorded, List<RecordBody> records) { }

    /** A case's records in short: which documents and deliveries have one. */
    public record CaseRecord(UUID documentId, int exportCycle, Instant deliveredAt, String recordSha256) { }

    @GetMapping("/documents/{documentId}")
    @RequireCapability(UserCapability.REDACTION_RECORD_VIEW)
    public ResponseEntity<DocumentRecords> document(@PathVariable String documentId, HttpServletRequest request) {
        RedactionRecordService.DocumentRecords found = service.ofDocument(reader(request), DocumentId.of(uuid(documentId)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DocumentRecords(
                !found.records().isEmpty(), found.records().stream().map(RecordBody::of).toList()));
    }

    @GetMapping(value = "/documents/{documentId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @RequireCapability(UserCapability.REDACTION_RECORD_VIEW)
    public ResponseEntity<byte[]> pdf(@PathVariable String documentId, @RequestParam(required = false) Integer cycle,
                                      HttpServletRequest request) {
        UUID id = uuid(documentId);
        byte[] pdf = service.pdf(reader(request), DocumentId.of(id), cycle);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        // The document's id, never its file name.
        headers.setContentDisposition(ContentDisposition.attachment().filename("redaction-record-" + id + ".pdf").build());
        headers.setCacheControl(CacheControl.noStore());
        headers.setContentLength(pdf.length);
        return ResponseEntity.ok().headers(headers).body(pdf);
    }

    @GetMapping("/cases/{packageId}")
    @RequireCapability(UserCapability.REDACTION_RECORD_VIEW)
    public ResponseEntity<List<CaseRecord>> ofCase(@PathVariable String packageId, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        List<CaseRecord> rows = service.ofCase(principal.tenantId(), PackageId.of(uuid(packageId))).stream()
                .map(r -> new CaseRecord(r.documentId(), r.exportCycle(), r.deliveredAt(), r.recordSha256())).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rows);
    }

    private RedactionRecordService.Reader reader(HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return new RedactionRecordService.Reader(principal.tenantId(), principal.actorId(),
                contextResolver.resolveCorrelationId(request));
    }

    private static UUID uuid(String raw) {
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            throw new ValidationException(LvErrorCode.CFG_001, "Not a valid id");
        }
    }
}
