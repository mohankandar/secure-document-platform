package com.securedoc.platform.api.platform;

import com.securedoc.platform.api.dto.WatchedFolderScanResponse;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService;
import com.securedoc.platform.application.intake.watched.trigger.TriggerMappingService;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.domain.document.SensitivityLevel;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.IntegrationConnectionId;
import com.securedoc.platform.domain.integration.IntegrationProviderType;
import com.securedoc.platform.api.security.UserCapability;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Task 0274: an entity's own watched folders (Admin > Integrations): their status, a scan now, and the level each gives
 * the files it picks up. Always the caller's current entity; another entity's connection is not found.
 */
@RestController
@RequestMapping("/api/v1/platform-admin/watched-folders")
public class EntityWatchedFolderController {
    private final EntityWatchedFolderScheduler scheduler;
    private final RequestContextResolver contextResolver;
    private final IntegrationConnectionService connections;
    private final WatchedFolderSettingsService settings;
    private final TriggerMappingService mappings;

    public EntityWatchedFolderController(EntityWatchedFolderScheduler scheduler, RequestContextResolver contextResolver,
                                         IntegrationConnectionService connections, WatchedFolderSettingsService settings,
                                         TriggerMappingService mappings) {
        this.scheduler = scheduler;
        this.contextResolver = contextResolver;
        this.connections = connections;
        this.settings = settings;
        this.mappings = mappings;
    }

    @GetMapping
    @RequireCapability(UserCapability.TECHNICAL_ADMIN_VIEW)
    public ResponseEntity<List<EntityWatchedFolderStatus>> status(HttpServletRequest request) {
        return ResponseEntity.ok(scheduler.status(contextResolver.resolvePrincipal(request).tenantId()));
    }

    @PostMapping("/{connectionId}/scan")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    public ResponseEntity<WatchedFolderScanResponse> scan(@PathVariable UUID connectionId, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(scheduler.scanManual(principal, new IntegrationConnectionId(connectionId),
                contextResolver.resolveCorrelationId(request)));
    }

    @GetMapping("/{connectionId}/settings")
    @RequireCapability(UserCapability.TECHNICAL_ADMIN_VIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<WatchedFolderSettingsResponse> settings(@PathVariable UUID connectionId, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        String key = folderKey(principal.tenantId(), connectionId);
        return ResponseEntity.ok(new WatchedFolderSettingsResponse(key, settings.sensitivityLevel(principal.tenantId(), key).name()));
    }

    @PutMapping("/{connectionId}/settings")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    @Transactional
    public ResponseEntity<WatchedFolderSettingsResponse> changeSettings(@PathVariable UUID connectionId,
            @RequestBody WatchedFolderSettingsRequest body, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        String key = folderKey(principal.tenantId(), connectionId);
        SensitivityLevel.Received level = SensitivityLevel.fromSource(body == null ? null : body.sensitivityLevel());
        if (body == null || body.sensitivityLevel() == null || level.unknown()) {
            throw new ValidationException(LvErrorCode.CFG_001, "sensitivityLevel must be STANDARD, CONFIDENTIAL or HIGHLY_CONFIDENTIAL");
        }
        SensitivityLevel saved = settings.changeSensitivityLevel(principal.tenantId(), principal.actorId(), key,
                level.level(), contextResolver.resolveCorrelationId(request));
        return ResponseEntity.ok(new WatchedFolderSettingsResponse(key, saved.name()));
    }

    /** Task 0293: how the folder's trigger file is found and read (version null: the installed default). */
    @GetMapping("/{connectionId}/trigger-mapping")
    @RequireCapability(UserCapability.TECHNICAL_ADMIN_VIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<TriggerMappingBody> triggerMapping(@PathVariable UUID connectionId, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        return ResponseEntity.ok(TriggerMappingBody.of(mappings.current(principal.tenantId(),
                folderKey(principal.tenantId(), connectionId))));
    }

    /** Task 0293: saves a new version and uses it from the next scan. */
    @PutMapping("/{connectionId}/trigger-mapping")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    @Transactional
    public ResponseEntity<TriggerMappingBody> saveTriggerMapping(@PathVariable UUID connectionId,
            @RequestBody TriggerMappingBody body, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        String key = folderKey(principal.tenantId(), connectionId);
        if (body == null) throw new ValidationException(LvErrorCode.CFG_001, "A mapping is needed");
        return ResponseEntity.ok(TriggerMappingBody.of(mappings.save(principal.tenantId(), principal.actorId(), key,
                body.rule(), contextResolver.resolveCorrelationId(request))));
    }

    /** Task 0293: the entity's case fields a mapping may fill (keys and labels, never a value). */
    @GetMapping("/{connectionId}/trigger-mapping/fields")
    @RequireCapability(UserCapability.TECHNICAL_ADMIN_VIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<List<TriggerMappingService.MappableField>> triggerMappingFields(@PathVariable UUID connectionId,
                                                                                         HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        folderKey(principal.tenantId(), connectionId);
        return ResponseEntity.ok(mappings.fields(principal.tenantId()));
    }

    @GetMapping("/{connectionId}/trigger-mapping/versions")
    @RequireCapability(UserCapability.TECHNICAL_ADMIN_VIEW)
    @Transactional(readOnly = true)
    public ResponseEntity<List<TriggerMappingBody>> triggerMappingVersions(@PathVariable UUID connectionId,
                                                                           HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        String key = folderKey(principal.tenantId(), connectionId);
        return ResponseEntity.ok(mappings.versions(principal.tenantId(), key).stream().map(TriggerMappingBody::of).toList());
    }

    /** Task 0293: go back: a new version equal to an earlier one. */
    @PostMapping("/{connectionId}/trigger-mapping/versions/{version}/restore")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    @Transactional
    public ResponseEntity<TriggerMappingBody> restoreTriggerMapping(@PathVariable UUID connectionId,
            @PathVariable int version, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        String key = folderKey(principal.tenantId(), connectionId);
        return ResponseEntity.ok(TriggerMappingBody.of(mappings.restore(principal.tenantId(), principal.actorId(), key,
                version, contextResolver.resolveCorrelationId(request))));
    }

    /** Task 0293: reads a sample trigger file; nothing is stored. A sensitive field's value is not returned. */
    @PostMapping("/{connectionId}/trigger-mapping/test")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    @Transactional(readOnly = true)
    public ResponseEntity<TriggerMappingService.TestResult> testTriggerMapping(@PathVariable UUID connectionId,
            @RequestBody TriggerMappingBody.TestRequest body, HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        String key = folderKey(principal.tenantId(), connectionId);
        if (body == null) throw new ValidationException(LvErrorCode.CFG_001, "A sample is needed");
        return ResponseEntity.ok(mappings.test(principal.tenantId(), key,
                body.mapping() == null ? null : body.mapping().rule(), body.bytes(), body.dropNames()));
    }

    /**
     * Task 0304: "Start from an example": lists what an example trigger file holds, so the admin picks fields instead
     * of typing paths. The example is held for this request only; nothing is stored, logged or audited.
     */
    @PostMapping("/{connectionId}/trigger-mapping/discover")
    @RequireCapability(UserCapability.TENANT_INTEGRATION_MANAGE)
    @Transactional(readOnly = true)
    public ResponseEntity<com.securedoc.platform.application.intake.watched.trigger.TriggerFileDiscoveryPort.Discovery>
            discoverTriggerMapping(@PathVariable UUID connectionId, @RequestBody TriggerMappingBody.DiscoverRequest body,
                                   HttpServletRequest request) {
        var principal = contextResolver.resolvePrincipal(request);
        String key = folderKey(principal.tenantId(), connectionId);
        if (body == null) throw new ValidationException(LvErrorCode.CFG_001, "An example file is needed");
        return ResponseEntity.ok(mappings.discover(principal.tenantId(), key, body.bytes()));
    }

    /** The folder's key, once the connection is found as one of this entity's watched folders. */
    private String folderKey(com.securedoc.platform.domain.identity.TenantId tenantId, UUID connectionId) {
        var folder = connections.get(tenantId, new IntegrationConnectionId(connectionId));
        if (folder.providerType() != IntegrationProviderType.WATCHED_FOLDER) {
            throw new ValidationException(LvErrorCode.CFG_001, "This connection is not a watched folder");
        }
        return WatchedFolderSettingsService.connectionFolder(connectionId);
    }
}
