package com.securedoc.platform.api.platform;

import com.securedoc.platform.api.dto.WatchedFolderScanResponse;
import com.securedoc.platform.api.security.RequireCapability;
import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.application.exception.ValidationException;
import com.securedoc.platform.application.intake.watched.WatchedFolderSettingsService;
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

    public EntityWatchedFolderController(EntityWatchedFolderScheduler scheduler, RequestContextResolver contextResolver,
                                         IntegrationConnectionService connections, WatchedFolderSettingsService settings) {
        this.scheduler = scheduler;
        this.contextResolver = contextResolver;
        this.connections = connections;
        this.settings = settings;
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

    /** The folder's key, once the connection is found as one of this entity's watched folders. */
    private String folderKey(com.securedoc.platform.domain.identity.TenantId tenantId, UUID connectionId) {
        var folder = connections.get(tenantId, new IntegrationConnectionId(connectionId));
        if (folder.providerType() != IntegrationProviderType.WATCHED_FOLDER) {
            throw new ValidationException(LvErrorCode.CFG_001, "This connection is not a watched folder");
        }
        return WatchedFolderSettingsService.connectionFolder(connectionId);
    }
}
