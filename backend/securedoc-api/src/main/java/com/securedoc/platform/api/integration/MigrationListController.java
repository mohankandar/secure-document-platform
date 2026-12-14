package com.securedoc.platform.api.integration;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.security.UserCapability;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.migration.MigrationListService;
import com.securedoc.platform.application.intake.migration.WorkListReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.intake.migration.MigrationList;
import com.securedoc.platform.domain.intake.migration.MigrationListSettings;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Task 0308 (R11): a migration source's work lists, for the entity's IT Administrator (Admin, Integrations, the
 * source, Work lists). The list file comes as base64 in JSON, as 0304's trigger-file example does; it is read and its
 * rows kept, the file itself is not stored. Contract numbers are returned to IT only (this capability).
 */
@RestController
@RequestMapping("/api/v1/integrations/{connectionId}/work-lists")
public class MigrationListController {

    private final MigrationListService service;
    private final RequestContextResolver contextResolver;

    public MigrationListController(MigrationListService service, RequestContextResolver contextResolver) {
        this.service = service;
        this.contextResolver = contextResolver;
    }

    /** The list's layout as the screen sends it. */
    public record LayoutBody(String delimiter, Boolean header) { }

    /**
     * An upload or a check.
     *
     * @param fileBase64               the list file's bytes
     * @param format                   DELIMITED, FIXED_WIDTH, XLSX, JSON or XML
     * @param rowsPath                 JSON and XML: the repeated item
     * @param contractNumber           where the contract number is
     * @param entityId                 where the entity ID is
     * @param fetchAgainEvenIfMigrated fetch a contract again even when it already has a migration case
     */
    public record UploadBody(String name, String fileBase64, String format, LayoutBody layout, String rowsPath,
                             String contractNumber, String entityId, Integer atATime, String windowStart,
                             String windowEnd, Integer slowSeconds, Boolean fetchAgainEvenIfMigrated) {
        @Override public String toString() { return "UploadBody[format=" + format + "]"; }

        MigrationListService.Upload upload() {
            TriggerFileRule.Format parsed;
            try {
                parsed = TriggerFileRule.Format.valueOf(format == null ? "" : format.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                throw new ValidationException(LvErrorCode.INT_050, "format must be DELIMITED, FIXED_WIDTH, XLSX, JSON or XML");
            }
            TriggerFileRule.Layout l = layout == null ? null
                    : new TriggerFileRule.Layout(layout.delimiter(), Boolean.TRUE.equals(layout.header()), null, null);
            MigrationListSettings d = MigrationListSettings.DEFAULT;
            MigrationListSettings settings;
            try {
                settings = new MigrationListSettings(atATime == null ? d.atATime() : atATime,
                        windowStart == null ? d.windowStart() : MigrationListSettings.time(windowStart, "windowStart"),
                        windowEnd == null ? d.windowEnd() : MigrationListSettings.time(windowEnd, "windowEnd"),
                        slowSeconds == null ? d.slowSeconds() : slowSeconds);
            } catch (IllegalArgumentException wrong) {
                throw new ValidationException(LvErrorCode.CFG_001, wrong.getMessage());
            }
            return new MigrationListService.Upload(name, new WorkListReaderPort.Format(parsed, l, rowsPath,
                    contractNumber, entityId), settings, Boolean.TRUE.equals(fetchAgainEvenIfMigrated));
        }

        byte[] bytes() { return decode(fileBase64); }
    }

    public record DiscoverBody(String fileBase64) {
        @Override public String toString() { return "DiscoverBody[]"; }
    }

    public record RowBody(int row, String contractNumber, String entityId) { }

    public record UploadAnswer(UUID listId, int rows, int toFetch, int otherEntity, int noContractNumber, int duplicates,
                               List<RowBody> preview) {
        static UploadAnswer of(MigrationListService.UploadResult r) {
            return new UploadAnswer(r.listId(), r.rows(), r.toFetch(), r.otherEntity(), r.noContract(), r.duplicates(),
                    r.preview().stream().map(p -> new RowBody(p.number(), p.contractNumber(), p.entityId())).toList());
        }
    }

    public record CountsBody(int rows, int waiting, int fetching, int fetched, int notFound, int skipped, int refused,
                             int failed, int duplicates, int left) {
        static CountsBody of(MigrationList.Counts c) {
            return new CountsBody(c.total(), c.waiting(), c.fetching(), c.fetched(), c.notFound(), c.skipped(),
                    c.refused(), c.failed(), c.duplicates(), c.left());
        }
    }

    public record ListBody(UUID id, String name, String state, int atATime, String windowStart, String windowEnd,
                           int slowSeconds, boolean fetchAgainEvenIfMigrated, Instant createdAt, Instant updatedAt,
                           CountsBody counts) {
        static ListBody of(MigrationListService.ListView v) {
            MigrationList l = v.list();
            return new ListBody(l.id(), l.name(), l.state().name(), l.settings().atATime(), l.settings().windowStartText(),
                    l.settings().windowEndText(), l.settings().slowSeconds(), l.forceRefetch(), l.createdAt(),
                    l.updatedAt(), CountsBody.of(v.counts()));
        }
    }

    /** 0304's "Start from an example": what the file holds, so the admin picks the two fields. Nothing is kept. */
    @PostMapping("/discover")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<TriggerFileDiscoveryPort.Discovery> discover(@PathVariable String connectionId,
                                                                      @RequestBody DiscoverBody body,
                                                                      HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        if (body == null) throw new ValidationException(LvErrorCode.INT_050, "An example file is needed");
        return ResponseEntity.ok(service.discover(principal.tenantId(), id(connectionId), decode(body.fileBase64())));
    }

    /** Reads the list with its settings and says what would be fetched; nothing is saved. */
    @PostMapping("/check")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<UploadAnswer> check(@PathVariable String connectionId, @RequestBody UploadBody body,
                                              HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        if (body == null) throw new ValidationException(LvErrorCode.INT_050, "A work list is needed");
        return ResponseEntity.ok(UploadAnswer.of(service.upload(principal.tenantId(), id(connectionId),
                principal.actorId(), body.upload(), body.bytes(), false)));
    }

    @PostMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<UploadAnswer> upload(@PathVariable String connectionId, @RequestBody UploadBody body,
                                               HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        if (body == null) throw new ValidationException(LvErrorCode.INT_050, "A work list is needed");
        return ResponseEntity.status(201).body(UploadAnswer.of(service.upload(principal.tenantId(), id(connectionId),
                principal.actorId(), body.upload(), body.bytes(), true)));
    }

    @GetMapping
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<List<ListBody>> lists(@PathVariable String connectionId, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(service.lists(principal.tenantId(), id(connectionId)).stream().map(ListBody::of).toList());
    }

    @GetMapping("/{listId}")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ListBody> get(@PathVariable String connectionId, @PathVariable String listId,
                                        HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(ListBody.of(own(service.get(principal.tenantId(), listId(listId)), connectionId)));
    }

    @PostMapping("/{listId}/pause")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ListBody> pause(@PathVariable String connectionId, @PathVariable String listId,
                                          HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        own(service.get(principal.tenantId(), listId(listId)), connectionId);
        return ResponseEntity.ok(ListBody.of(service.pause(principal.tenantId(), listId(listId), principal.actorId())));
    }

    @PostMapping("/{listId}/resume")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ListBody> resume(@PathVariable String connectionId, @PathVariable String listId,
                                           HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        own(service.get(principal.tenantId(), listId(listId)), connectionId);
        return ResponseEntity.ok(ListBody.of(service.resume(principal.tenantId(), listId(listId), principal.actorId())));
    }

    @PostMapping("/{listId}/cancel")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<ListBody> cancel(@PathVariable String connectionId, @PathVariable String listId,
                                           HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        own(service.get(principal.tenantId(), listId(listId)), connectionId);
        return ResponseEntity.ok(ListBody.of(service.cancel(principal.tenantId(), listId(listId), principal.actorId())));
    }

    /** Every row with its state and reason, as CSV (formula-safe). Not cached. */
    @GetMapping("/{listId}/reconciliation")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<byte[]> reconciliation(@PathVariable String connectionId, @PathVariable String listId,
                                                 HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        own(service.get(principal.tenantId(), listId(listId)), connectionId);
        byte[] csv = service.reconciliation(principal.tenantId(), listId(listId)).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("work-list-" + listId(listId) + "-reconciliation.csv").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(csv);
    }

    /** A list is reached only under its own source. */
    private static MigrationListService.ListView own(MigrationListService.ListView view, String connectionId) {
        if (!view.list().connectionId().equals(id(connectionId))) {
            throw new com.securedoc.platform.application.exception.NotFoundException("MigrationList", view.list().id().toString());
        }
        return view;
    }

    private static IntegrationConnectionId id(String raw) {
        try {
            return IntegrationConnectionId.fromString(raw);
        } catch (RuntimeException e) {
            throw new ValidationException(LvErrorCode.CFG_003, "Invalid integration connection id");
        }
    }

    private static UUID listId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (RuntimeException e) {
            throw new ValidationException(LvErrorCode.CFG_001, "Invalid work list id");
        }
    }

    static byte[] decode(String base64) {
        if (base64 == null || base64.isBlank()) throw new ValidationException(LvErrorCode.INT_050, "A work list file is needed");
        try {
            return Base64.getDecoder().decode(base64.strip());
        } catch (IllegalArgumentException wrong) {
            throw new ValidationException(LvErrorCode.INT_050, "The file is not valid base64");
        }
    }
}
